package pe.edu.tecsup.grifo.terminal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * El secreto de activación y la credencial del equipo viajan en cookies HttpOnly cuando el cliente es el
 * navegador (docs/v2/backend.md 4.1). Criterios:
 * 1. Sin X-Grifo-Cliente todo responde como hoy: secreto y credencial en el cuerpo, sin cookies.
 * 2. Con la cabecera, solicitar deja grifo_activacion y el cuerpo no trae el secreto; canjear toma el
 *    secreto de la cookie, deja grifo_terminal (400 días) y el cuerpo no trae la credencial.
 * 3. operadores, login-pin y login (con desdeTerminal) toman la credencial de la cookie y la reemiten.
 * 4. Sin cuerpo ni cookie, 400 con el mensaje de siempre; desvinculado el equipo, la cookie falla como
 *    una credencial inválida.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CredencialEnCookieTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String CLIENTE = "X-Grifo-Cliente";
    private static final long CUATROCIENTOS_DIAS = 400L * 24 * 3600;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private UsuarioRepository usuarios;
    @Autowired
    private RolRepository roles;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @PersistenceContext
    private EntityManager em;

    private String admin;
    private int terminal;
    private int operador;

    @BeforeEach
    void preparar() throws Exception {
        usuarios.save(new Usuario("cook.admin", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("ADMIN").orElseThrow()));
        operador = usuarios.save(new Usuario("cook.operador", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("OPERADOR").orElseThrow())).getId().intValue();
        jdbc.update("UPDATE usuario SET pin_hash = ? WHERE id = ?", passwordEncoder.encode("2580"), operador);
        em.flush();
        em.clear();
        admin = JsonPath.read(json(post("/api/v1/auth/login"), "{\"username\":\"cook.admin\",\"password\":\""
                + CLAVE + "\"}", false, null).getResponse().getContentAsString(), "$.token");
        terminal = jdbc.queryForObject("SELECT id FROM terminal WHERE estacion_id = 1 AND numero = 5",
                Integer.class);
    }

    @Test
    void sinLaCabeceraTodoResponde_comoAntes() throws Exception {
        MvcResult solicitud = json(post("/api/v1/activacion/solicitudes"), "{\"referencia\":\"PC\"}", false, null);
        assertThat(solicitud.getResponse().getStatus()).isEqualTo(201);
        assertThat(solicitud.getResponse().getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
        String secreto = JsonPath.read(solicitud.getResponse().getContentAsString(), "$.secreto");
        long id = id(solicitud);
        String codigo = aprobar(id);

        MvcResult canje = json(post("/api/v1/activacion/canje"), canje(id, secreto, codigo), false, null);
        assertThat(canje.getResponse().getStatus()).isEqualTo(200);
        assertThat(canje.getResponse().getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
        assertThat((String) JsonPath.read(canje.getResponse().getContentAsString(), "$.credencial")).isNotBlank();

        // La cookie se ignora sin la cabecera: el canje sin secreto en el cuerpo es un 400.
        MvcResult sinSecreto = json(post("/api/v1/activacion/canje"),
                "{\"solicitudId\":" + id + ",\"codigo\":\"X\"}", false, new Cookie("grifo_activacion", secreto));
        assertThat(sinSecreto.getResponse().getStatus()).isEqualTo(400);
        assertThat(sinSecreto.getResponse().getContentAsString())
                .contains("\"secreto\":\"Falta el secreto del equipo\"");
    }

    @Test
    void solicitarDejaElSecretoEnLaCookieYNoEnElCuerpo() throws Exception {
        MvcResult solicitud = json(post("/api/v1/activacion/solicitudes"), "{\"referencia\":\"PC\"}", true, null);
        assertThat(solicitud.getResponse().getStatus()).isEqualTo(201);
        String cookie = solicitud.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(cookie).startsWith("grifo_activacion=").contains("HttpOnly", "SameSite=Strict",
                "Path=/api/v1/activacion");
        long maxAge = maxAge(cookie);
        // Aprobada tarde (minuto 29) el código vale 15 minutos más: la cookie dura 30 + 15 minutos.
        assertThat(maxAge).isBetween(2640L, 2700L);
        String secreto = valor(cookie);
        assertThat(solicitud.getResponse().getContentAsString()).doesNotContain(secreto)
                .contains("solicitudId", "venceEn");
    }

    @Test
    void elCanjeTomaElSecretoDeLaCookieYDejaLaCredencialEnOtra() throws Exception {
        MvcResult solicitud = json(post("/api/v1/activacion/solicitudes"), "{\"referencia\":\"PC\"}", true, null);
        String secreto = valor(solicitud.getResponse().getHeader(HttpHeaders.SET_COOKIE));
        long id = id(solicitud);
        String codigo = aprobar(id);

        MvcResult canje = json(post("/api/v1/activacion/canje"),
                "{\"solicitudId\":" + id + ",\"codigo\":\"" + codigo + "\"}", true,
                new Cookie("grifo_activacion", secreto));
        assertThat(canje.getResponse().getStatus()).isEqualTo(200);
        String credencial = credencialDe(canje);
        assertThat(credencial).isNotBlank();
        assertThat(canje.getResponse().getContentAsString()).doesNotContain(credencial).contains("\"05\"");
        String terminalCookie = cookie(canje, "grifo_terminal");
        assertThat(terminalCookie).contains("HttpOnly", "SameSite=Strict", "Path=/api/v1/auth");
        assertThat(maxAge(terminalCookie)).isBetween(CUATROCIENTOS_DIAS - 60, CUATROCIENTOS_DIAS);
        assertThat(maxAge(cookie(canje, "grifo_activacion"))).isZero();
    }

    @Test
    void operadoresYLoginPinTomanLaCredencialDeLaCookie() throws Exception {
        String credencial = activarComoNavegador();
        Cookie cookie = new Cookie("grifo_terminal", credencial);

        MvcResult operadores = json(post("/api/v1/auth/terminal/operadores"), "{}", true, cookie);
        assertThat(operadores.getResponse().getStatus()).isEqualTo(200);
        assertThat(operadores.getResponse().getContentAsString()).contains("cook.operador");
        assertThat(maxAge(cookie(operadores, "grifo_terminal"))).isBetween(CUATROCIENTOS_DIAS - 60,
                CUATROCIENTOS_DIAS);

        MvcResult ingreso = json(post("/api/v1/auth/login-pin"),
                "{\"usuarioId\":" + operador + ",\"pin\":\"2580\"}", true, cookie);
        assertThat(ingreso.getResponse().getStatus()).isEqualTo(200);
        assertThat(ingreso.getResponse().getContentAsString()).contains("\"05\"");
        assertThat(valor(cookie(ingreso, "grifo_terminal"))).isEqualTo(credencial);
        assertThat(maxAge(cookie(ingreso, "grifo_terminal"))).isGreaterThan(CUATROCIENTOS_DIAS - 60);
    }

    @Test
    void elLoginConContrasenaUsaLaCookieSoloDesdeLaTerminal() throws Exception {
        String credencial = activarComoNavegador();
        Cookie cookie = new Cookie("grifo_terminal", credencial);
        String operadorLogin = "{\"username\":\"cook.operador\",\"password\":\"" + CLAVE + "\"";

        MvcResult desdeTerminal = json(post("/api/v1/auth/login"), operadorLogin + ",\"desdeTerminal\":true}",
                true, cookie);
        assertThat(desdeTerminal.getResponse().getStatus()).isEqualTo(200);
        assertThat(desdeTerminal.getResponse().getContentAsString()).contains("\"05\"");
        assertThat(cookie(desdeTerminal, "grifo_terminal")).contains("Max-Age=");

        // Un ingreso del panel en un equipo que tiene la cookie sigue siendo del panel: el operador no entra.
        MvcResult panel = json(post("/api/v1/auth/login"), operadorLogin + "}", true, cookie);
        assertThat(panel.getResponse().getStatus()).isEqualTo(403);
        MvcResult panelAdmin = json(post("/api/v1/auth/login"),
                "{\"username\":\"cook.admin\",\"password\":\"" + CLAVE + "\"}", true, cookie);
        assertThat(panelAdmin.getResponse().getStatus()).isEqualTo(200);
        assertThat(panelAdmin.getResponse().getContentAsString()).doesNotContain("\"terminal\":{");
        // Con la cabecera y desdeTerminal pero sin cookie ni credencial: 400, no un ingreso del panel.
        MvcResult sinCookie = json(post("/api/v1/auth/login"), operadorLogin + ",\"desdeTerminal\":true}", true,
                null);
        assertThat(sinCookie.getResponse().getStatus()).isEqualTo(400);
        assertThat(sinCookie.getResponse().getContentAsString())
                .contains("\"terminal\":\"La credencial de la terminal es obligatoria\"");
        // Sin la cabecera, desdeTerminal no lee la cookie.
        assertThat(json(post("/api/v1/auth/login"), operadorLogin + ",\"desdeTerminal\":true}", false, cookie)
                .getResponse().getStatus()).isEqualTo(403);
    }

    @Test
    void sinCuerpoNiCookieEsUn400ConElMensajeDeSiempre() throws Exception {
        for (String ruta : List.of("/api/v1/auth/terminal/operadores", "/api/v1/auth/login-pin")) {
            MvcResult sinNada = json(post(ruta), "{\"usuarioId\":1,\"pin\":\"2580\"}", true, null);
            assertThat(sinNada.getResponse().getStatus()).isEqualTo(400);
            assertThat(sinNada.getResponse().getContentAsString())
                    .contains("\"terminal\":\"La credencial de la terminal es obligatoria\"");
        }
        MvcResult canje = json(post("/api/v1/activacion/canje"), "{\"solicitudId\":1,\"codigo\":\"AAAA-BBBB\"}",
                true, null);
        assertThat(canje.getResponse().getStatus()).isEqualTo(400);
        assertThat(canje.getResponse().getContentAsString())
                .contains("\"secreto\":\"Falta el secreto del equipo\"");
        // Sin la cabecera la cookie no cuenta.
        assertThat(json(post("/api/v1/auth/terminal/operadores"), "{}", false,
                new Cookie("grifo_terminal", "x")).getResponse().getStatus()).isEqualTo(400);
    }

    @Test
    void trasDesvincularLaCookieFallaComoUnaCredencialInvalida() throws Exception {
        String credencial = activarComoNavegador();
        Cookie cookie = new Cookie("grifo_terminal", credencial);
        MvcResult invalida = json(post("/api/v1/auth/terminal/operadores"), "{\"terminal\":\"inventada\"}", false,
                null);
        assertThat(json(post("/api/v1/auth/terminal/operadores"), "{}", true, cookie).getResponse().getStatus())
                .isEqualTo(200);

        mvc.perform(post("/api/v1/terminales/" + terminal + "/desvincular").header("Authorization",
                "Bearer " + admin)).andExpect(status().isOk());
        em.flush();
        em.clear();

        MvcResult desvinculada = json(post("/api/v1/auth/terminal/operadores"), "{}", true, cookie);
        assertThat(desvinculada.getResponse().getStatus()).isEqualTo(invalida.getResponse().getStatus())
                .isEqualTo(403);
        assertThat(desvinculada.getResponse().getContentAsString())
                .isEqualTo(invalida.getResponse().getContentAsString());
    }

    // ---------- ayudas ----------

    private String activarComoNavegador() throws Exception {
        MvcResult solicitud = json(post("/api/v1/activacion/solicitudes"), "{\"referencia\":\"PC\"}", true, null);
        String secreto = valor(solicitud.getResponse().getHeader(HttpHeaders.SET_COOKIE));
        long id = id(solicitud);
        MvcResult canje = json(post("/api/v1/activacion/canje"),
                "{\"solicitudId\":" + id + ",\"codigo\":\"" + aprobar(id) + "\"}", true,
                new Cookie("grifo_activacion", secreto));
        em.flush();
        return credencialDe(canje);
    }

    private String aprobar(long id) throws Exception {
        String respuesta = mvc.perform(post("/api/v1/terminales/activaciones/" + id + "/aprobar")
                        .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"terminalId\":" + terminal + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(respuesta, "$.codigo");
    }

    private MvcResult json(MockHttpServletRequestBuilder peticion, String cuerpo, boolean navegador, Cookie cookie)
            throws Exception {
        peticion.contentType(MediaType.APPLICATION_JSON).content(cuerpo);
        if (navegador) {
            peticion.header(CLIENTE, "navegador");
        }
        if (cookie != null) {
            peticion.cookie(cookie);
        }
        return mvc.perform(peticion).andReturn();
    }

    private static String canje(long id, String secreto, String codigo) {
        return "{\"solicitudId\":" + id + ",\"secreto\":\"" + secreto + "\",\"codigo\":\"" + codigo + "\"}";
    }

    private static long id(MvcResult solicitud) throws Exception {
        return ((Number) JsonPath.read(solicitud.getResponse().getContentAsString(), "$.solicitudId")).longValue();
    }

    /** El valor de la cookie grifo_terminal que dejó el canje. */
    private static String credencialDe(MvcResult canje) {
        return valor(cookie(canje, "grifo_terminal"));
    }

    private static String cookie(MvcResult resultado, String nombre) {
        return resultado.getResponse().getHeaders(HttpHeaders.SET_COOKIE).stream()
                .filter(c -> c.startsWith(nombre + "=")).findFirst().orElseThrow();
    }

    private static String valor(String setCookie) {
        String par = setCookie.split(";")[0];
        return par.substring(par.indexOf('=') + 1);
    }

    private static long maxAge(String setCookie) {
        for (String parte : setCookie.split(";")) {
            if (parte.trim().startsWith("Max-Age=")) {
                return Long.parseLong(parte.trim().substring("Max-Age=".length()));
            }
        }
        throw new AssertionError("La cookie no trae Max-Age: " + setCookie);
    }
}
