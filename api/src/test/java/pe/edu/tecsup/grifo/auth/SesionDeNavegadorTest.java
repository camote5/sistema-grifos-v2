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
import java.time.Instant;
import java.util.ArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.List;
import java.util.Map;
import org.hamcrest.Matchers;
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
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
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
    private static final String COOKIE_TERMINAL = "grifo_renovacion_terminal";
    private static final String CANAL = "X-Grifo-Canal";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JwtDecoder decodificador;
    @Autowired
    private JwtEncoder firmador;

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
        jdbc.update("UPDATE terminal SET activo = true WHERE codigo = 'T-PRUEBA'");
    }

    // ---------- 1. sin la cabecera, igual que hoy ----------

    @Test
    void sinLaCabeceraElIngresoSigueIgual() throws Exception {
        login("nav.admin", null, false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiraEnSegundos").value(28800))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        assertThat(filasDe(admin)).isZero();
        String token = JsonPath.read(login("nav.admin", null, false).andReturn().getResponse().getContentAsString(),
                "$.token");
        assertThat(decodificador.decode(token).getClaims()).doesNotContainKey("nav");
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
                "Secure");
        // Max-Age: lo que le queda a la familia, 12 horas al ingresar (menos lo que tardó la petición).
        assertThat(maxAgeDe(respuesta)).isBetween(43100L, 43200L);
        Jwt acceso = decodificador.decode(JsonPath.read(respuesta.getResponse().getContentAsString(), "$.token"));
        assertThat(Duration.between(acceso.getIssuedAt(), acceso.getExpiresAt())).isEqualTo(Duration.ofMinutes(15));
        assertThat(acceso.getClaimAsBoolean("nav")).isTrue();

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
    void laCookieRotadaDuraLoQueLeQuedaALaFamilia() throws Exception {
        String valor = valorDe(login("nav.admin", null, true).andReturn());
        jdbc.update("UPDATE sesion_renovacion SET vence_en = now() + interval '1 hour' WHERE usuario_id = ?", admin);
        MvcResult renovada = renovarSesion(valor, true).andExpect(status().isOk()).andReturn();
        assertThat(maxAgeDe(renovada)).isBetween(3500L, 3600L);
        Jwt acceso = decodificador.decode(JsonPath.read(renovada.getResponse().getContentAsString(), "$.token"));
        assertThat(acceso.getClaimAsBoolean("nav")).isTrue();
    }

    @Test
    void unTokenViejoEnAuthorizationNoImpideRenovar() throws Exception {
        String valor = valorDe(login("nav.admin", null, true).andReturn());
        Instant antes = Instant.now().minus(Duration.ofHours(1));
        String vencido = firmador.encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(),
                JwtClaimsSet.builder().issuer("grifo-api").subject("nav.admin").issuedAt(antes)
                        .expiresAt(antes.plus(Duration.ofMinutes(15))).claim("uid", admin).claim("rol", "ADMIN")
                        .build()))
                .getTokenValue();
        String siguiente = valorDe(mvc.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador")
                        .header("Authorization", "Bearer " + vencido).cookie(new Cookie(COOKIE, valor)))
                .andExpect(status().isOk()).andReturn());
        mvc.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador")
                        .header("Authorization", "Bearer basura").cookie(new Cookie(COOKIE, siguiente)))
                .andExpect(status().isOk());
        // En las demás rutas el token vencido sigue sin servir.
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + vencido))
                .andExpect(status().isUnauthorized());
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
    void dosRenovacionesALaVezConLaMismaCookieSoloUnaPasaYLaFamiliaQuedaRevocada() throws Exception {
        String valor = valorDe(login("nav.admin", null, true).andReturn());
        CyclicBarrier salida = new CyclicBarrier(2);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            List<Future<Integer>> estados = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                estados.add(hilos.submit(() -> {
                    salida.await(10, TimeUnit.SECONDS);
                    return renovarSesion(valor, true).andReturn().getResponse().getStatus();
                }));
            }
            List<Integer> resultados = new ArrayList<>();
            for (Future<Integer> estado : estados) {
                resultados.add(estado.get(30, TimeUnit.SECONDS));
            }
            assertThat(resultados).containsExactlyInAnyOrder(200, 401);
        } finally {
            hilos.shutdownNow();
        }
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM sesion_renovacion WHERE usuario_id = ? AND revocado_en IS NULL", Integer.class,
                admin)).isZero();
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
    void conContrasenaEnLaTerminalLaFamiliaNoPasaDelVencimientoDeLaSesion() throws Exception {
        MvcResult ingreso = login("nav.admin", Acceso.CREDENCIAL, true)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.expiraEnSegundos").value(900))
                .andExpect(jsonPath("$.terminal.codigo").value("T-PRUEBA"))
                .andReturn();
        long sesion = sesionDe(JsonPath.read(ingreso.getResponse().getContentAsString(), "$.token"));
        Map<String, Object> fila = jdbc.queryForMap("SELECT r.sesion_terminal_id, r.vence_en <= s.vence_en AS dentro "
                + "FROM sesion_renovacion r JOIN sesion_terminal s ON s.id = r.sesion_terminal_id "
                + "WHERE r.usuario_id = ?", admin);
        assertThat(((Number) fila.get("sesion_terminal_id")).longValue()).isEqualTo(sesion);
        assertThat(fila.get("dentro")).isEqualTo(true);
        // La sesión de terminal vence a las 8 horas: la cookie no dura más.
        assertThat(maxAgeDe(ingreso)).isBetween(28700L, 28800L);
    }

    @Test
    void conLaSesionDeTerminalVencidaNoSeRenuevaPeroNoSeRevoca() throws Exception {
        String valor = valorDe(loginPin(mvc, true).andReturn());
        jdbc.update("UPDATE sesion_terminal SET vence_en = now() - interval '1 minute' WHERE usuario_id = ?", operador);
        renovarSesion(valor, true).andExpect(status().isUnauthorized());
        assertThat(sinUsarNiRevocar(operador)).isEqualTo(1);
    }

    @Test
    void conLaTerminalDesactivadaNoSeRenuevaPeroNoSeRevoca() throws Exception {
        String valor = valorDe(loginPin(mvc, true).andReturn());
        jdbc.update("UPDATE terminal SET activo = false WHERE codigo = 'T-PRUEBA'");
        renovarSesion(valor, true).andExpect(status().isUnauthorized());
        assertThat(sinUsarNiRevocar(operador)).isEqualTo(1);
    }

    @Test
    void elTokenDeTrabajoDelNavegadorNoSeCambiaEnRenovar() throws Exception {
        String token = JsonPath.read(loginPin(mvc, true).andReturn().getResponse().getContentAsString(), "$.token");
        mvc.perform(post("/api/v1/auth/renovar").header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(Matchers.containsString("renovar-sesion")));
        mvc.perform(post("/api/v1/auth/renovar").header("Authorization", "Bearer " + token)
                        .header(CLIENTE, "navegador"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        assertThat(filasDe(operador)).isEqualTo(1);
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
        void elIngresoPendienteNoRecibeCookieHastaQueSeApruebaYSoloUnaVez() throws Exception {
            String pendiente = JsonPath.read(loginPin(mvcConAprobacion, true)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.terminal.estado").value("PENDIENTE"))
                    // El token pendiente solo sirve para esperar: dura como hoy (8 horas) y no lleva cookie.
                    .andExpect(jsonPath("$.expiraEnSegundos").value(28800))
                    .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                    .andReturn().getResponse().getContentAsString(), "$.token");
            assertThat(filasDe(operador)).isZero();
            assertThat(decodificadorConAprobacion.decode(pendiente).getClaimAsBoolean("nav")).isTrue();
            long sesion = aprobar(pendiente);

            // El token del navegador no se cambia por uno de 8 horas sin la cabecera.
            renovar(pendiente, false).andExpect(status().isForbidden());
            assertThat(filasDe(operador)).isZero();

            MvcResult trabajo = renovar(pendiente, true)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.expiraEnSegundos").value(900))
                    .andReturn();
            assertThat(trabajo.getResponse().getHeader(HttpHeaders.SET_COOKIE)).startsWith(COOKIE + "=");
            assertThat(jdbc.queryForObject("SELECT sesion_terminal_id FROM sesion_renovacion WHERE usuario_id = ?",
                    Long.class, operador)).isEqualTo(sesion);

            // Otra vez con el mismo token pendiente: no se abre otra familia.
            renovar(pendiente, true).andExpect(status().isConflict())
                    .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
            assertThat(filasDe(operador)).isEqualTo(1);

            String renovado = JsonPath.read(mvcConAprobacion.perform(post("/api/v1/auth/renovar-sesion")
                            .header(CLIENTE, "navegador").cookie(new Cookie(COOKIE, valorDe(trabajo))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.terminal.estado").value("APROBADA"))
                    .andReturn().getResponse().getContentAsString(), "$.token");
            assertThat(decodificadorConAprobacion.decode(renovado).getClaims()).doesNotContainKey("pen");
        }

        @Test
        void laAppMovilRenuevaComoHoy() throws Exception {
            String pendiente = JsonPath.read(loginPin(mvcConAprobacion, false)
                    .andExpect(jsonPath("$.expiraEnSegundos").value(28800))
                    .andReturn().getResponse().getContentAsString(), "$.token");
            assertThat(decodificadorConAprobacion.decode(pendiente).getClaims()).doesNotContainKey("nav");
            aprobar(pendiente);
            for (int i = 0; i < 2; i++) {
                String trabajo = JsonPath.read(renovar(pendiente, false)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.expiraEnSegundos").value(28800))
                        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                        .andReturn().getResponse().getContentAsString(), "$.token");
                assertThat(decodificadorConAprobacion.decode(trabajo).getClaims()).doesNotContainKey("nav");
            }
            assertThat(filasDe(operador)).isZero();
        }

        private long aprobar(String pendiente) throws Exception {
            long sesion = ((Number) decodificadorConAprobacion.decode(pendiente).getClaims().get("sid")).longValue();
            String delAdmin = JsonPath.read(login(mvcConAprobacion, "nav.admin", null, false)
                    .andReturn().getResponse().getContentAsString(), "$.token");
            mvcConAprobacion.perform(post("/api/v1/terminales/sesiones/" + sesion + "/aprobar")
                    .header("Authorization", "Bearer " + delAdmin)).andExpect(status().isOk());
            return sesion;
        }

        private ResultActions renovar(String token, boolean navegador) throws Exception {
            var peticion = post("/api/v1/auth/renovar").header("Authorization", "Bearer " + token);
            return mvcConAprobacion.perform(navegador ? peticion.header(CLIENTE, "navegador") : peticion);
        }
    }

    // ---------- 6. una cookie por canal ----------

    @Test
    void elCanalTerminalDejaSuPropiaCookieYNoLaDelPanel() throws Exception {
        MvcResult ingreso = loginPin(mvc, true, "terminal").andExpect(status().isOk()).andReturn();
        List<String> cookies = ingreso.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(cookies).anyMatch(c -> c.startsWith(COOKIE_TERMINAL + "="));
        assertThat(cookies).noneMatch(c -> c.startsWith(COOKIE + "="));
        assertThat(cookies.stream().filter(c -> c.startsWith(COOKIE_TERMINAL + "=")).findFirst().orElseThrow())
                .contains("Path=/api/v1/auth", "HttpOnly", "SameSite=Strict", "Secure");

        login("nav.admin", null, true, "admin").andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, Matchers.startsWith(COOKIE + "=")));
    }

    @Test
    void renovarPorElCanalTerminalConLaCookieDelPanelResponde401YNoRevocaLaFamiliaDelPanel() throws Exception {
        String panel = valorDe(login("nav.admin", null, true, "admin").andExpect(status().isOk()).andReturn());
        mvc.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador").header(CANAL, "terminal")
                .cookie(new Cookie(COOKIE, panel))).andExpect(status().isUnauthorized());
        assertThat(sinUsarNiRevocar(admin)).isEqualTo(1);
        mvc.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador").header(CANAL, "admin")
                .cookie(new Cookie(COOKIE, panel))).andExpect(status().isOk());
    }

    @Test
    void renovarPorElCanalTerminalUsaLaCookieDeLaTerminalYLaReemiteConSuNombre() throws Exception {
        MvcResult ingreso = loginPin(mvc, true, "terminal").andReturn();
        String valor = valorDe(ingreso, COOKIE_TERMINAL);
        MvcResult renovada = mvc.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador")
                .header(CANAL, "terminal").cookie(new Cookie(COOKIE_TERMINAL, valor)))
                .andExpect(status().isOk()).andReturn();
        List<String> cookies = renovada.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(cookies).hasSize(1).allMatch(c -> c.startsWith(COOKIE_TERMINAL + "="));
        assertThat(valorDe(renovada, COOKIE_TERMINAL)).isNotEqualTo(valor);
    }

    @Test
    void salirPorUnCanalNoTocaLaCookieNiLaFamiliaDelOtro() throws Exception {
        String panel = valorDe(login("nav.admin", null, true, "admin").andReturn());
        String delPanel = JsonPath.read(login("nav.admin", null, true, "admin").andReturn().getResponse()
                .getContentAsString(), "$.token");
        String terminal = valorDe(loginPin(mvc, true, "terminal").andReturn(), COOKIE_TERMINAL);

        MvcResult salida = mvc.perform(post("/api/v1/auth/salir").header(CLIENTE, "navegador").header(CANAL, "admin")
                .header("Authorization", "Bearer " + delPanel).cookie(new Cookie(COOKIE, panel),
                        new Cookie(COOKIE_TERMINAL, terminal)))
                .andExpect(status().isNoContent()).andReturn();
        List<String> cookies = salida.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(cookies).hasSize(1).allMatch(c -> c.startsWith(COOKIE + "=;") || c.startsWith(COOKIE + "=\"\""));
        mvc.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador").header(CANAL, "terminal")
                .cookie(new Cookie(COOKIE_TERMINAL, terminal))).andExpect(status().isOk());
    }

    @Test
    void salirPorElCanalTerminalBorraLaCookieDeLaTerminalYRevocaSuFamilia() throws Exception {
        MvcResult ingreso = loginPin(mvc, true, "terminal").andReturn();
        String terminal = valorDe(ingreso, COOKIE_TERMINAL);
        String token = JsonPath.read(ingreso.getResponse().getContentAsString(), "$.token");
        MvcResult salida = mvc.perform(post("/api/v1/auth/salir").header(CLIENTE, "navegador")
                .header(CANAL, "terminal").header("Authorization", "Bearer " + token)
                .cookie(new Cookie(COOKIE_TERMINAL, terminal))).andExpect(status().isNoContent()).andReturn();
        List<String> cookies = salida.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        assertThat(cookies).hasSize(1).allMatch(c -> c.startsWith(COOKIE_TERMINAL + "=") && c.contains("Max-Age=0"));
        mvc.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador").header(CANAL, "terminal")
                .cookie(new Cookie(COOKIE_TERMINAL, terminal))).andExpect(status().isUnauthorized());
    }

    @Test
    void sinCanalSeComportaComoHoy() throws Exception {
        MvcResult ingreso = login("nav.admin", null, true).andReturn();
        assertThat(ingreso.getResponse().getHeaders(HttpHeaders.SET_COOKIE)).hasSize(1)
                .allMatch(c -> c.startsWith(COOKIE + "="));
        renovarSesion(valorDe(ingreso), true).andExpect(status().isOk());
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

    private ResultActions login(String username, String credencial, boolean navegador, String canal)
            throws Exception {
        String terminal = credencial == null ? "" : ",\"terminal\":\"" + credencial + "\"";
        var peticion = post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + CLAVE + "\"" + terminal + "}")
                .header(CANAL, canal);
        return mvc.perform(navegador ? peticion.header(CLIENTE, "navegador") : peticion);
    }

    private ResultActions login(MockMvc cliente, String username, String credencial, boolean navegador)
            throws Exception {
        String terminal = credencial == null ? "" : ",\"terminal\":\"" + credencial + "\"";
        var peticion = post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + CLAVE + "\"" + terminal + "}");
        return cliente.perform(navegador ? peticion.header(CLIENTE, "navegador") : peticion);
    }

    private ResultActions loginPin(MockMvc cliente, boolean navegador, String canal) throws Exception {
        var peticion = post("/api/v1/auth/login-pin").contentType(MediaType.APPLICATION_JSON)
                .content("{\"terminal\":\"" + Acceso.CREDENCIAL + "\",\"usuarioId\":" + operador + ",\"pin\":\"" + PIN
                        + "\"}").header(CANAL, canal);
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
        return valorDe(respuesta, COOKIE);
    }

    private static String valorDe(MvcResult respuesta, String nombre) {
        String setCookie = respuesta.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(c -> c.startsWith(nombre + "=")).findFirst().orElse(null);
        assertThat(setCookie).as("Set-Cookie " + nombre).isNotNull();
        return setCookie.substring(nombre.length() + 1, setCookie.indexOf(';'));
    }

    private static long maxAgeDe(MvcResult respuesta) {
        String setCookie = respuesta.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        Matcher maxAge = Pattern.compile("Max-Age=(\\d+)").matcher(setCookie);
        assertThat(maxAge.find()).as("Max-Age en " + setCookie).isTrue();
        return Long.parseLong(maxAge.group(1));
    }

    private int sinUsarNiRevocar(int usuario) {
        return jdbc.queryForObject("SELECT count(*) FROM sesion_renovacion WHERE usuario_id = ? "
                + "AND revocado_en IS NULL AND usado_en IS NULL", Integer.class, usuario);
    }

    private int filasDe(int usuario) {
        return jdbc.queryForObject("SELECT count(*) FROM sesion_renovacion WHERE usuario_id = ?", Integer.class,
                usuario);
    }

    private long sesionDe(String token) {
        return ((Number) decodificador.decode(token).getClaims().get("sid")).longValue();
    }
}
