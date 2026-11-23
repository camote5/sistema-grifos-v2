package pe.edu.tecsup.grifo.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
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
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import pe.edu.tecsup.grifo.comun.Secretos;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Cada forma de terminar una sesión deja inservible la cookie de renovación del navegador, al instante y
 * sin esperar a que alguien intente renovar (docs/v2/backend.md 4.2, punto 6): salir, cerrar o rechazar la
 * sesión de terminal, desvincular el equipo, desactivar al usuario y cambiar o restablecer su contraseña.
 * Cada caso comprueba la fila (revocado_en) y el 401 de renovar-sesion. La sesión del panel de otro usuario
 * sigue renovando.
 *
 * Sin @Transactional: la renovación corre en transacciones propias y debe ver lo confirmado.
 */
@SpringBootTest
@AutoConfigureMockMvc
class RevocacionDeSesionTest {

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

    private int admin;
    private int operador;
    private int otro;
    private int terminalId;

    @BeforeEach
    void preparar() {
        terminalId = Acceso.terminal(jdbc);
        admin = crearUsuario("rev.admin", "ADMIN");
        otro = crearUsuario("rev.otro", "ADMIN");
        operador = crearUsuario("rev.operador", "OPERADOR");
        jdbc.update("UPDATE usuario SET pin_hash = ? WHERE id = ?", passwordEncoder.encode(PIN), operador);
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM sesion_renovacion WHERE usuario_id IN (?, ?, ?)", admin, otro, operador);
        jdbc.update("DELETE FROM sesion_terminal WHERE usuario_id IN (?, ?, ?)", admin, otro, operador);
        jdbc.update("DELETE FROM intento_login WHERE username LIKE 'rev.%'");
        jdbc.update("DELETE FROM usuario WHERE id IN (?, ?, ?)", admin, otro, operador);
        jdbc.update("UPDATE terminal SET activo = true, credencial_hash = ?, activada_en = now() "
                + "WHERE codigo = 'T-PRUEBA'", Secretos.sha256(Acceso.CREDENCIAL));
    }

    @Test
    void salirRevocaLaCookieYLaBorra() throws Exception {
        MvcResult ingreso = loginPin(mvc, true).andReturn();
        String valor = valorDe(ingreso);
        String otraDelPanel = valorDe(login("rev.otro", true).andReturn());

        MvcResult salida = mvc.perform(post("/api/v1/auth/salir").header("Authorization", "Bearer " + tokenDe(ingreso))
                        .cookie(new Cookie(COOKIE, valor)))
                .andExpect(status().isNoContent()).andReturn();

        String setCookie = salida.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).startsWith(COOKIE + "=;").contains("Max-Age=0", "Path=/api/v1/auth");
        assertRevocadas(operador);
        renovarSesion(valor).andExpect(status().isUnauthorized());
        // Y la sesión de terminal se cerró, como antes.
        assertThat(jdbc.queryForObject("SELECT motivo_fin FROM sesion_terminal WHERE usuario_id = ?", String.class,
                operador)).isEqualTo("SALIDA");
        // La sesión del panel de otro usuario sigue renovando.
        renovarSesion(otraDelPanel).andExpect(status().isOk());
    }

    @Test
    void salirDelPanelRevocaSuFamiliaYSinCookieIgualBorra() throws Exception {
        MvcResult ingreso = login("rev.admin", true).andReturn();
        String valor = valorDe(ingreso);
        String segunda = valorDe(renovarSesion(valor).andExpect(status().isOk()).andReturn());
        String delOtro = valorDe(login("rev.otro", true).andReturn());

        // Solo el token y la cookie ya rotada: se revoca la familia entera.
        mvc.perform(post("/api/v1/auth/salir").header("Authorization", "Bearer " + tokenDe(ingreso))
                        .cookie(new Cookie(COOKIE, segunda)))
                .andExpect(status().isNoContent());
        assertRevocadas(admin);
        renovarSesion(segunda).andExpect(status().isUnauthorized());
        renovarSesion(delOtro).andExpect(status().isOk());

        // Sin cookie (otra pestaña ya salió): no falla y también borra.
        String sinCookie = mvc.perform(post("/api/v1/auth/salir")
                        .header("Authorization", "Bearer " + tokenDe(ingreso)))
                .andExpect(status().isNoContent()).andReturn().getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(sinCookie).contains("Max-Age=0");
    }

    @Test
    void cerrarLaSesionDeTerminalComoAdministradorRevocaLaCookie() throws Exception {
        String valor = valorDe(loginPin(mvc, true).andReturn());
        String delOtro = valorDe(login("rev.otro", true).andReturn());
        long sesion = jdbc.queryForObject("SELECT id FROM sesion_terminal WHERE usuario_id = ?", Long.class, operador);

        mvc.perform(post("/api/v1/terminales/sesiones/" + sesion + "/cerrar")
                        .header("Authorization", "Bearer " + tokenAdmin()))
                .andExpect(status().isOk());

        assertRevocadas(operador);
        renovarSesion(valor).andExpect(status().isUnauthorized());
        renovarSesion(delOtro).andExpect(status().isOk());
    }

    @Test
    void desvincularElEquipoRevocaLasCookiesDeSusSesiones() throws Exception {
        String valor = valorDe(loginPin(mvc, true).andReturn());
        String delAdminEnTerminal = valorDe(login("rev.admin", Acceso.CREDENCIAL, true).andReturn());
        String delOtro = valorDe(login("rev.otro", true).andReturn());

        mvc.perform(post("/api/v1/terminales/" + terminalId + "/desvincular")
                        .header("Authorization", "Bearer " + tokenAdmin()))
                .andExpect(status().isOk());

        assertRevocadas(operador);
        assertRevocadas(admin);
        renovarSesion(valor).andExpect(status().isUnauthorized());
        renovarSesion(delAdminEnTerminal).andExpect(status().isUnauthorized());
        renovarSesion(delOtro).andExpect(status().isOk());
    }

    @Test
    void desactivarLaTerminalRevocaLasCookiesDeSusSesiones() throws Exception {
        String valor = valorDe(loginPin(mvc, true).andReturn());

        mvc.perform(put("/api/v1/terminales/" + terminalId).header("Authorization", "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Terminal de prueba\",\"islaId\":null,\"activo\":false}"))
                .andExpect(status().isOk());

        assertRevocadas(operador);
        renovarSesion(valor).andExpect(status().isUnauthorized());
    }

    @Test
    void desactivarAlUsuarioRevocaTodasSusCookies() throws Exception {
        // Una cuenta con dos sesiones del panel y una en la terminal.
        String delPanel = valorDe(login("rev.otro", true).andReturn());
        String delPanel2 = valorDe(login("rev.otro", true).andReturn());
        String enTerminal = valorDe(login("rev.otro", Acceso.CREDENCIAL, true).andReturn());
        String delAdmin = valorDe(login("rev.admin", true).andReturn());

        mvc.perform(put("/api/v1/usuarios/" + otro).header("Authorization", "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"rol\":\"ADMIN\",\"activo\":false}"))
                .andExpect(status().isOk());

        assertRevocadas(otro);
        renovarSesion(delPanel).andExpect(status().isUnauthorized());
        renovarSesion(delPanel2).andExpect(status().isUnauthorized());
        renovarSesion(enTerminal).andExpect(status().isUnauthorized());
        renovarSesion(delAdmin).andExpect(status().isOk());
    }

    @Test
    void cambiarMiClaveRevocaTodasMisCookies() throws Exception {
        MvcResult ingreso = login("rev.otro", true).andReturn();
        String valor = valorDe(ingreso);
        String otraPestana = valorDe(login("rev.otro", true).andReturn());
        String delAdmin = valorDe(login("rev.admin", true).andReturn());

        mvc.perform(post("/api/v1/auth/clave").header("Authorization", "Bearer " + tokenDe(ingreso))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"actual\":\"" + CLAVE + "\",\"nueva\":\"otra-clave-segura-456\"}"))
                .andExpect(status().isNoContent());

        assertRevocadas(otro);
        renovarSesion(valor).andExpect(status().isUnauthorized());
        renovarSesion(otraPestana).andExpect(status().isUnauthorized());
        renovarSesion(delAdmin).andExpect(status().isOk());
    }

    @Test
    void restablecerLaClaveDeOtroUsuarioRevocaSusCookies() throws Exception {
        String valor = valorDe(login("rev.otro", true).andReturn());
        String delAdmin = valorDe(login("rev.admin", true).andReturn());

        mvc.perform(post("/api/v1/usuarios/" + otro + "/clave").header("Authorization", "Bearer " + tokenAdmin())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"otra-clave-segura-456\"}"))
                .andExpect(status().isNoContent());

        assertRevocadas(otro);
        renovarSesion(valor).andExpect(status().isUnauthorized());
        renovarSesion(delAdmin).andExpect(status().isOk());
    }

    /** Con la aprobación de ingresos activa, como en producción. */
    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @TestPropertySource(properties = "grifo.terminales.aprobar-ingresos=true")
    class ConAprobacionDeIngresos {

        @Autowired
        private MockMvc mvcConAprobacion;
        @Autowired
        private AuthService servicio;

        @Test
        void rechazarElIngresoRevocaLasCookiesDeLaSesion() throws Exception {
            // Un ingreso pendiente no recibe cookie: se le pone una fila a mano para ver que el rechazo la revoca.
            String pendiente = JsonPath.read(loginPin(mvcConAprobacion, true).andReturn().getResponse()
                    .getContentAsString(), "$.token");
            long sesion = jdbc.queryForObject("SELECT id FROM sesion_terminal WHERE usuario_id = ?", Long.class,
                    operador);
            String valor = "cookie-de-prueba-" + UUID.randomUUID();
            jdbc.update("INSERT INTO sesion_renovacion (usuario_id, sesion_terminal_id, familia, token_hash, "
                    + "creado_en, vence_en) VALUES (?, ?, ?, ?, now(), now() + interval '1 hour')", operador, sesion,
                    UUID.randomUUID(), Secretos.sha256(valor));
            assertThat(pendiente).isNotBlank();

            String delAdmin = JsonPath.read(login(mvcConAprobacion, "rev.admin", null, false).andReturn()
                    .getResponse().getContentAsString(), "$.token");
            mvcConAprobacion.perform(post("/api/v1/terminales/sesiones/" + sesion + "/rechazar")
                            .header("Authorization", "Bearer " + delAdmin).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"motivo\":\"no\"}"))
                    .andExpect(status().isOk());

            assertRevocadas(operador);
            mvcConAprobacion.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador")
                            .cookie(new Cookie(COOKIE, valor)))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void trasUnRoboElTokenPendienteNoAbreOtraFamilia() throws Exception {
            String pendiente = JsonPath.read(loginPin(mvcConAprobacion, true).andReturn().getResponse()
                    .getContentAsString(), "$.token");
            aprobar(pendiente);
            String primera = valorDe(renovar(pendiente).andExpect(status().isOk()).andReturn());
            renovarSesionCon(mvcConAprobacion, primera).andExpect(status().isOk());
            // La misma cookie otra vez: copiada, se revoca la familia.
            renovarSesionCon(mvcConAprobacion, primera).andExpect(status().isUnauthorized());
            assertRevocadas(operador);

            // El token pendiente sigue vigente, pero su sesión se cerró con el robo: no deshace la revocación.
            renovar(pendiente).andExpect(status().isForbidden());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_renovacion WHERE usuario_id = ? "
                    + "AND revocado_en IS NULL", Integer.class, operador)).isZero();
        }

        /**
         * Una cookie reusada (una respuesta de rotación perdida en el wifi de la playa, o dos renovaciones
         * cruzadas) revoca la familia y cierra la sesión de terminal como REVOCADA: el operador vuelve a
         * ingresar con su PIN sin que el administrador libere nada.
         */
        @Test
        void unRoboCierraLaSesionDeTerminalYElOperadorVuelveAIngresar() throws Exception {
            String pendiente = JsonPath.read(loginPin(mvcConAprobacion, true).andReturn().getResponse()
                    .getContentAsString(), "$.token");
            aprobar(pendiente);
            String primera = valorDe(renovar(pendiente).andExpect(status().isOk()).andReturn());
            renovarSesionCon(mvcConAprobacion, primera).andExpect(status().isOk());
            renovarSesionCon(mvcConAprobacion, primera).andExpect(status().isUnauthorized());

            assertRevocadas(operador);
            assertThat(jdbc.queryForObject("SELECT motivo_fin FROM sesion_terminal WHERE usuario_id = ?",
                    String.class, operador)).isEqualTo("REVOCADA");
            assertThat(jdbc.queryForObject("SELECT fin IS NOT NULL FROM sesion_terminal WHERE usuario_id = ?",
                    Boolean.class, operador)).isTrue();

            // Vuelve a ingresar: un ingreso nuevo, pendiente de aprobación como siempre.
            loginPin(mvcConAprobacion, true).andExpect(status().isOk())
                    .andExpect(jsonPath("$.terminal.estado").value("PENDIENTE"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_terminal WHERE usuario_id = ? "
                    + "AND fin IS NULL", Integer.class, operador)).isOne();
        }

        @Test
        void trasUnRoboElTokenDeAccesoYaNoVende() throws Exception {
            String pendiente = JsonPath.read(loginPin(mvcConAprobacion, true).andReturn().getResponse()
                    .getContentAsString(), "$.token");
            aprobar(pendiente);
            String primera = valorDe(renovar(pendiente).andExpect(status().isOk()).andReturn());
            // El ladrón renueva primero y se queda con un token de acceso vigente.
            String delLadron = tokenDe(renovarSesionCon(mvcConAprobacion, primera)
                    .andExpect(status().isOk()).andReturn());
            renovarSesionCon(mvcConAprobacion, primera).andExpect(status().isUnauthorized());

            mvcConAprobacion.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + delLadron)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(VentaJson.boleta().galones(1, "1").pago("EFECTIVO", "16.50").json()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.detail")
                            .value("Tu sesión en esta terminal ya se cerró; vuelve a iniciar sesión"));
        }

        /**
         * Si se pierde la respuesta de /auth/renovar, repetirla responde 409 (la sesión ya tiene su familia).
         * El cliente sale con el token pendiente que aún tiene, lo que cierra esa sesión, y muestra el PIN.
         */
        @Test
        void unConflictoAlRenovarSeResuelveSaliendoConElTokenPendiente() throws Exception {
            String pendiente = JsonPath.read(loginPin(mvcConAprobacion, true).andReturn().getResponse()
                    .getContentAsString(), "$.token");
            aprobar(pendiente);
            renovar(pendiente).andExpect(status().isOk());
            renovar(pendiente).andExpect(status().isConflict());

            mvcConAprobacion.perform(post("/api/v1/auth/salir").header("Authorization", "Bearer " + pendiente)
                            .header(CLIENTE, "navegador"))
                    .andExpect(status().isNoContent());
            assertThat(jdbc.queryForObject("SELECT motivo_fin FROM sesion_terminal WHERE usuario_id = ?",
                    String.class, operador)).isEqualTo("SALIDA");

            loginPin(mvcConAprobacion, true).andExpect(status().isOk());
        }

        /**
         * El validador del token ya rechaza a un usuario inactivo antes de llegar aquí; la regla del servicio
         * no depende de eso: se prueba llamándolo directo.
         */
        @Test
        void renovarConUnUsuarioDesactivadoSeRechazaYNoAbreFamilia() throws Exception {
            String pendiente = JsonPath.read(loginPin(mvcConAprobacion, true).andReturn().getResponse()
                    .getContentAsString(), "$.token");
            aprobar(pendiente);
            long sesion = jdbc.queryForObject("SELECT id FROM sesion_terminal WHERE usuario_id = ?", Long.class,
                    operador);
            jdbc.update("UPDATE usuario SET activo = false WHERE id = ?", operador);

            assertThatThrownBy(() -> servicio.renovar(
                    new Sesion(operador, "rev.operador", "OPERADOR", terminalId, sesion, null),
                    true, false, true, null))
                    .isInstanceOf(CredencialesInvalidasException.class);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_renovacion WHERE usuario_id = ?",
                    Integer.class, operador)).isZero();
        }

        private void aprobar(String pendiente) throws Exception {
            long sesion = jdbc.queryForObject("SELECT id FROM sesion_terminal WHERE usuario_id = ?", Long.class,
                    operador);
            String delAdmin = JsonPath.read(login(mvcConAprobacion, "rev.admin", null, false).andReturn()
                    .getResponse().getContentAsString(), "$.token");
            mvcConAprobacion.perform(post("/api/v1/terminales/sesiones/" + sesion + "/aprobar")
                    .header("Authorization", "Bearer " + delAdmin)).andExpect(status().isOk());
            assertThat(pendiente).isNotBlank();
        }

        private ResultActions renovar(String token) throws Exception {
            return mvcConAprobacion.perform(post("/api/v1/auth/renovar").header("Authorization", "Bearer " + token)
                    .header(CLIENTE, "navegador"));
        }
    }

    // ---------- ayudas ----------

    private void assertRevocadas(int usuario) {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_renovacion WHERE usuario_id = ? "
                + "AND revocado_en IS NULL", Integer.class, usuario))
                .as("cookies sin revocar del usuario " + usuario).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_renovacion WHERE usuario_id = ?", Integer.class,
                usuario)).as("tiene cookies").isPositive();
    }

    /** El token del administrador de la prueba, sin navegador: no deja cookies. */
    private String tokenAdmin() throws Exception {
        return tokenDe(login(mvc, "rev.admin", null, false).andReturn());
    }

    private static String tokenDe(MvcResult respuesta) throws Exception {
        return JsonPath.read(respuesta.getResponse().getContentAsString(), "$.token");
    }

    private int crearUsuario(String username, String rol) {
        return jdbc.queryForObject("INSERT INTO usuario (username, password_hash, rol_id) "
                + "SELECT ?, ?, id FROM rol WHERE codigo = ? RETURNING id", Integer.class, username,
                passwordEncoder.encode(CLAVE), rol);
    }

    private ResultActions login(String username, boolean navegador) throws Exception {
        return login(mvc, username, null, navegador);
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

    private ResultActions renovarSesion(String valor) throws Exception {
        return renovarSesionCon(mvc, valor);
    }

    private static ResultActions renovarSesionCon(MockMvc cliente, String valor) throws Exception {
        return cliente.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador")
                .cookie(new Cookie(COOKIE, valor)));
    }

    /** El valor de la cookie de renovación que dejó la respuesta. */
    private static String valorDe(MvcResult respuesta) {
        String setCookie = respuesta.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).as("Set-Cookie").startsWith(COOKIE + "=");
        return setCookie.substring(COOKIE.length() + 1, setCookie.indexOf(';'));
    }
}
