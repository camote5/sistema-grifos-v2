package pe.edu.tecsup.grifo.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.sql.Timestamp;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import pe.edu.tecsup.grifo.comun.Secretos;
import pe.edu.tecsup.grifo.prueba.Acceso;

/**
 * Sesión del navegador (docs/v2/backend.md 4.2, V26). Criterios:
 * 1. Sin la cabecera X-Grifo-Cliente todo responde como hoy (token de 8 horas, sin cookie).
 * 2. Con ella, acceso de 15 minutos y cookie grifo_renovacion HttpOnly; en la base solo su SHA-256.
 * 3. renovar-sesion exige cabecera (403) y cookie vigente (401); rota la cookie en cada uso.
 * 4. Una cookie ya usada (copiada) revoca toda la familia, también la última emitida, y la
 *    revocación queda aunque la respuesta sea 401.
 * 5. En la terminal la cookie lleva su sesión; un ingreso pendiente no la recibe hasta que se aprueba.
 *
 * Sin @Transactional: la renovación corre en transacciones propias y debe ver lo confirmado, como en
 * producción. Borra al final lo que creó.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SesionDeNavegadorTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String PIN = "2580";
    private static final String CLIENTE = "X-Grifo-Cliente";
    private static final String COOKIE = "grifo_renovacion";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtDecoder decodificador;

    private int admin;
    private int operador;

    @BeforeEach
    void preparar() {
        Acceso.terminal(jdbc);
        admin = crearUsuario("nav.admin", "ADMIN");
        operador = crearUsuario("nav.operador", "OPERADOR");
        jdbc.update("UPDATE usuario SET pin_hash = ? WHERE id = ?", passwordEncoder.encode(PIN), operador);
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM sesion_renovacion WHERE usuario_id IN (?, ?)", admin, operador);
        jdbc.update("DELETE FROM sesion_terminal WHERE usuario_id IN (?, ?)", admin, operador);
        jdbc.update("DELETE FROM intento_login WHERE username LIKE 'nav.%'");
        jdbc.update("DELETE FROM usuario WHERE id IN (?, ?)", admin, operador);
    }

    // ---------- 1. sin la cabecera, igual que hoy ----------

    @Test
    void sinLaCabeceraElIngresoSigueIgual() throws Exception {
        login("nav.admin", null, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiraEnSegundos").value(28800))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        assertThat(filasDe(admin)).isZero();
    }

    // ---------- 2. con la cabecera ----------

    @Test
    void conLaCabeceraElAccesoDuraQuinceMinutosYQuedaLaCookie() throws Exception {
        MvcResult respuesta = login("nav.admin", null, true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiraEnSegundos").value(900))
                .andReturn();
        String setCookie = respuesta.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).startsWith(COOKIE + "=").contains("Path=/api/v1/auth", "HttpOnly", "SameSite=Strict",
                "Secure", "Max-Age=43200");
        Jwt acceso = decodificador.decode(JsonPath.read(respuesta.getResponse().getContentAsString(), "$.token"));
        assertThat(Duration.between(acceso.getIssuedAt(), acceso.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));

        String valor = valorDe(respuesta);
        Map<String, Object> fila = jdbc.queryForMap("SELECT * FROM sesion_renovacion WHERE usuario_id = ?", admin);
        assertThat(fila.get("token_hash")).isEqualTo(Secretos.sha256(valor));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_renovacion WHERE token_hash = ?", Integer.class,
                valor)).isZero();
        assertThat(fila.get("sesion_terminal_id")).isNull();
        assertThat(Duration.between(((Timestamp) fila.get("creado_en")).toInstant(),
                ((Timestamp) fila.get("vence_en")).toInstant())).isEqualTo(Duration.ofHours(12));
    }

    // ---------- 3. renovar-sesion ----------

    @Test
    void renovarConCookieYCabeceraDaOtroAccesoYOtraCookie() throws Exception {
        MvcResult ingreso = login("nav.admin", null, true).andReturn();
        String token = JsonPath.read(ingreso.getResponse().getContentAsString(), "$.token");
        String valor = valorDe(ingreso);

        MvcResult renovada = renovarSesion(valor, true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiraEnSegundos").value(900))
                .andExpect(jsonPath("$.usuario.username").value("nav.admin"))
                .andReturn();
        String nuevoToken = JsonPath.read(renovada.getResponse().getContentAsString(), "$.token");
        String nuevoValor = valorDe(renovada);
        // Un token recién emitido (en el mismo segundo puede coincidir byte a byte con el anterior: no lleva jti).
        assertThat(decodificador.decode(nuevoToken).getExpiresAt())
                .isAfterOrEqualTo(decodificador.decode(token).getExpiresAt());
        assertThat(nuevoValor).isNotEqualTo(valor);
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + nuevoToken))
                .andExpect(status().isOk());

        // La anterior queda usada; la nueva es de la misma familia y no alarga el vencimiento.
        List<Map<String, Object>> filas = jdbc.queryForList(
                "SELECT * FROM sesion_renovacion WHERE usuario_id = ? ORDER BY id", admin);
        assertThat(filas).hasSize(2);
        assertThat(filas.get(0).get("usado_en")).isNotNull();
        assertThat(filas.get(1).get("usado_en")).isNull();
        assertThat(filas.get(1).get("familia")).isEqualTo(filas.get(0).get("familia"));
        assertThat(filas.get(1).get("vence_en")).isEqualTo(filas.get(0).get("vence_en"));
        // Y la nueva también sirve.
        renovarSesion(nuevoValor, true).andExpect(status().isOk());
    }

    @Test
    void sinLaCabeceraNoSeRenueva() throws Exception {
        String valor = valorDe(login("nav.admin", null, true).andReturn());
        renovarSesion(valor, false).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "otro").cookie(new Cookie(COOKIE, valor)))
                .andExpect(status().isForbidden());
        // La cookie no se gastó.
        renovarSesion(valor, true).andExpect(status().isOk());
    }

    @Test
    void sinCookieOConUnaInventadaResponde401() throws Exception {
        mvc.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador"))
                .andExpect(status().isUnauthorized());
        renovarSesion("inventada", true).andExpect(status().isUnauthorized());
    }

    @Test
    void unaCookieVencidaResponde401() throws Exception {
        String valor = valorDe(login("nav.admin", null, true).andReturn());
        jdbc.update("UPDATE sesion_renovacion SET vence_en = now() - interval '1 minute' WHERE usuario_id = ?", admin);
        renovarSesion(valor, true).andExpect(status().isUnauthorized());
    }

    // ---------- 4. cookie copiada ----------

    @Test
    void usarOtraVezUnaCookieRevocaTodaLaFamilia() throws Exception {
        String primera = valorDe(login("nav.admin", null, true).andReturn());
        String segunda = valorDe(renovarSesion(primera, true).andExpect(status().isOk()).andReturn());

        renovarSesion(primera, true).andExpect(status().isUnauthorized());

        // La revocación quedó confirmada aunque la respuesta fue 401.
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM sesion_renovacion WHERE usuario_id = ? AND revocado_en IS NULL", Integer.class,
                admin)).isZero();
        assertThat(filasDe(admin)).isEqualTo(2);
        // La última emitida tampoco sirve.
        renovarSesion(segunda, true).andExpect(status().isUnauthorized());
    }

    @Test
    void otraSesionDelMismoUsuarioNoSeToca() throws Exception {
        String robada = valorDe(login("nav.admin", null, true).andReturn());
        String otra = valorDe(login("nav.admin", null, true).andReturn());
        renovarSesion(robada, true).andExpect(status().isOk());
        renovarSesion(robada, true).andExpect(status().isUnauthorized());
        renovarSesion(otra, true).andExpect(status().isOk());
    }

    @Test
    void unUsuarioDesactivadoOUnaSesionCerradaNoRenuevan() throws Exception {
        String valor = valorDe(loginPin(mvc, true).andReturn());
        jdbc.update("UPDATE sesion_terminal SET fin = now(), motivo_fin = 'SALIDA' WHERE usuario_id = ?", operador);
        renovarSesion(valor, true).andExpect(status().isUnauthorized());

        String delAdmin = valorDe(login("nav.admin", null, true).andReturn());
        jdbc.update("UPDATE usuario SET activo = false WHERE id = ?", admin);
        renovarSesion(delAdmin, true).andExpect(status().isUnauthorized());
    }

    // ---------- 5. terminal ----------

    @Test
    void conPinLaCookieGuardaLaSesionDeTerminal() throws Exception {
        MvcResult ingreso = loginPin(mvc, true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiraEnSegundos").value(900))
                .andReturn();
        long sesion = sesionDe(JsonPath.read(ingreso.getResponse().getContentAsString(), "$.token"));
        assertThat(jdbc.queryForObject("SELECT sesion_terminal_id FROM sesion_renovacion WHERE usuario_id = ?",
                Long.class, operador)).isEqualTo(sesion);

        MvcResult renovada = renovarSesion(valorDe(ingreso), true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.terminal.sesionId").value(sesion))
                .andExpect(jsonPath("$.terminal.codigo").value("T-PRUEBA"))
                .andReturn();
        String token = JsonPath.read(renovada.getResponse().getContentAsString(), "$.token");
        assertThat(sesionDe(token)).isEqualTo(sesion);
        mvc.perform(get("/api/v1/productos").header("Authorization", "Bearer " + token)).andExpect(status().isOk());
    }

    @Test
    void conPinSinLaCabeceraSigueIgual() throws Exception {
        loginPin(mvc, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiraEnSegundos").value(28800))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        assertThat(filasDe(operador)).isZero();
    }

    /** Con la aprobación de ingresos activa, como en producción. */
    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @TestPropertySource(properties = "grifo.terminales.aprobar-ingresos=true")
    class ConAprobacionDeIngresos {

        @Autowired
        private MockMvc mvcConAprobacion;
        // Cada contexto firma con su propia llave temporal: los tokens se leen con su decodificador.
        @Autowired
        private JwtDecoder decodificadorConAprobacion;

        @Test
        void elIngresoPendienteNoRecibeCookieHastaQueSeAprueba() throws Exception {
            String pendiente = JsonPath.read(loginPin(mvcConAprobacion, true)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.terminal.estado").value("PENDIENTE"))
                    .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                    .andReturn().getResponse().getContentAsString(), "$.token");
            assertThat(filasDe(operador)).isZero();
            long sesion = ((Number) decodificadorConAprobacion.decode(pendiente).getClaims().get("sid")).longValue();

            String delAdmin = JsonPath.read(login(mvcConAprobacion, "nav.admin", null, false)
                    .andReturn().getResponse().getContentAsString(), "$.token");
            mvcConAprobacion.perform(post("/api/v1/terminales/sesiones/" + sesion + "/aprobar")
                    .header("Authorization", "Bearer " + delAdmin)).andExpect(status().isOk());

            // Sin la cabecera, /auth/renovar responde como hoy.
            mvcConAprobacion.perform(post("/api/v1/auth/renovar").header("Authorization", "Bearer " + pendiente))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.expiraEnSegundos").value(28800))
                    .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
            assertThat(filasDe(operador)).isZero();

            MvcResult trabajo = mvcConAprobacion.perform(post("/api/v1/auth/renovar")
                            .header("Authorization", "Bearer " + pendiente).header(CLIENTE, "navegador"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.expiraEnSegundos").value(900))
                    .andReturn();
            assertThat(trabajo.getResponse().getHeader(HttpHeaders.SET_COOKIE)).startsWith(COOKIE + "=");
            assertThat(jdbc.queryForObject("SELECT sesion_terminal_id FROM sesion_renovacion WHERE usuario_id = ?",
                    Long.class, operador)).isEqualTo(sesion);

            String renovado = JsonPath.read(mvcConAprobacion.perform(post("/api/v1/auth/renovar-sesion")
                            .header(CLIENTE, "navegador").cookie(new Cookie(COOKIE, valorDe(trabajo))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.terminal.estado").value("APROBADA"))
                    .andReturn().getResponse().getContentAsString(), "$.token");
            assertThat(decodificadorConAprobacion.decode(renovado).getClaims()).doesNotContainKey("pen");
        }
    }

    // ---------- ayudas ----------

    private int crearUsuario(String username, String rol) {
        return jdbc.queryForObject("INSERT INTO usuario (username, password_hash, rol_id) "
                + "SELECT ?, ?, id FROM rol WHERE codigo = ? RETURNING id", Integer.class, username,
                passwordEncoder.encode(CLAVE), rol);
    }

    private ResultActions login(String username, String credencial, boolean navegador) throws Exception {
        return login(mvc, username, credencial, navegador);
    }

    private ResultActions login(MockMvc cliente, String username, String credencial, boolean navegador)
            throws Exception {
        String terminal = credencial == null ? "" : ",\"terminal\":\"" + credencial + "\"";
        var peticion = post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + CLAVE + "\"" + terminal + "}");
        return cliente.perform(navegador ? peticion.header(CLIENTE, "navegador") : peticion);
    }

    private ResultActions loginPin(MockMvc cliente, boolean navegador) throws Exception {
        var peticion = post("/api/v1/auth/login-pin").contentType(MediaType.APPLICATION_JSON)
                .content("{\"terminal\":\"" + Acceso.CREDENCIAL + "\",\"usuarioId\":" + operador + ",\"pin\":\"" + PIN
                        + "\"}");
        return cliente.perform(navegador ? peticion.header(CLIENTE, "navegador") : peticion);
    }

    private ResultActions renovarSesion(String valor, boolean conCabecera) throws Exception {
        var peticion = post("/api/v1/auth/renovar-sesion").cookie(new Cookie(COOKIE, valor));
        return mvc.perform(conCabecera ? peticion.header(CLIENTE, "navegador") : peticion);
    }

    /** El valor de la cookie de renovación que dejó la respuesta. */
    private static String valorDe(MvcResult respuesta) {
        String setCookie = respuesta.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).as("Set-Cookie").startsWith(COOKIE + "=");
        return setCookie.substring(COOKIE.length() + 1, setCookie.indexOf(';'));
    }

    private int filasDe(int usuario) {
        return jdbc.queryForObject("SELECT count(*) FROM sesion_renovacion WHERE usuario_id = ?", Integer.class,
                usuario);
    }

    private long sesionDe(String token) {
        return ((Number) decodificador.decode(token).getClaims().get("sid")).longValue();
    }
}
