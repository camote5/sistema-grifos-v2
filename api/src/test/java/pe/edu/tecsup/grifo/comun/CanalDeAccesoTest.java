package pe.edu.tecsup.grifo.comun;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import pe.edu.tecsup.grifo.prueba.Acceso;

/**
 * Cada enlace (admin o terminales) lo aplica la API al navegador (docs/v2/backend.md 4.1): nginx pone
 * X-Grifo-Canal por puerto. Sin X-Grifo-Cliente (app móvil) o sin canal (desarrollo) no se restringe nada.
 * Sin @Transactional: la renovación corre en transacciones propias.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CanalDeAccesoTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String PIN = "2580";
    private static final String CLIENTE = "X-Grifo-Cliente";
    private static final String CANAL = "X-Grifo-Canal";
    private static final String COOKIE = "grifo_renovacion";
    private static final String MSG_OPERADOR = "Los operadores entran por el enlace de terminales.";
    private static final String MSG_ADMIN =
            "El administrador y el dueño entran por su propio enlace, no por el de terminales.";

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
        admin = crearUsuario("canal.admin", "ADMIN");
        operador = crearUsuario("canal.operador", "OPERADOR");
        jdbc.update("UPDATE usuario SET pin_hash = ? WHERE id = ?", passwordEncoder.encode(PIN), operador);
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM sesion_renovacion WHERE usuario_id IN (?, ?)", admin, operador);
        jdbc.update("DELETE FROM sesion_terminal WHERE usuario_id IN (?, ?)", admin, operador);
        jdbc.update("DELETE FROM intento_login WHERE username LIKE 'canal.%'");
        jdbc.update("DELETE FROM usuario WHERE id IN (?, ?)", admin, operador);
    }

    @Test
    void operadorPorElEnlaceAdminEsRechazadoYNoAbreSesion() throws Exception {
        login("canal.operador", Acceso.CREDENCIAL, "navegador", "admin")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(MSG_OPERADOR));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_terminal WHERE usuario_id = ?", Integer.class,
                operador)).isZero();
    }

    @Test
    void adminPorElEnlaceDeTerminalesEsRechazado() throws Exception {
        login("canal.admin", null, "navegador", "terminal")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(MSG_ADMIN));
    }

    @Test
    void adminPorSuEnlaceEntraYElTokenLlevaElCanal() throws Exception {
        MvcResult r = login("canal.admin", null, "navegador", "admin").andExpect(status().isOk()).andReturn();
        assertThat(decodificador.decode(token(r)).getClaimAsString("can")).isEqualTo("admin");
    }

    @Test
    void loginPinPorElEnlaceAdminEsRechazado() throws Exception {
        mvc.perform(post("/api/v1/auth/login-pin").contentType(MediaType.APPLICATION_JSON)
                        .header(CLIENTE, "navegador").header(CANAL, "admin")
                        .content("{\"terminal\":\"" + Acceso.CREDENCIAL + "\",\"usuarioId\":" + operador
                                + ",\"pin\":\"" + PIN + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(MSG_OPERADOR));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_terminal WHERE usuario_id = ?", Integer.class,
                operador)).isZero();
    }

    @Test
    void cuentaDeServicioNoEntraPorElEnlaceAdmin() throws Exception {
        int reportes = crearUsuario("canal.reportes", "REPORTES");
        try {
            login("canal.reportes", null, "navegador", "admin")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.detail").value(MSG_OPERADOR));
        } finally {
            jdbc.update("DELETE FROM usuario WHERE id = ?", reportes);
        }
    }

    @Test
    void tokenDeUnEnlaceNoSirveEnElOtro() throws Exception {
        String token = token(login("canal.admin", null, "navegador", "admin").andReturn());
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + token).header(CANAL, "terminal"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Esta sesión es del otro enlace; vuelve a iniciar sesión"));
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + token).header(CANAL, "admin"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
    }

    @Test
    void sinXGrifoClienteLaAppMovilNoSeRestringe() throws Exception {
        MvcResult r = login("canal.operador", Acceso.CREDENCIAL, null, "admin").andExpect(status().isOk())
                .andReturn();
        assertThat(decodificador.decode(token(r)).getClaims()).doesNotContainKey("can");
    }

    @Test
    void sinCabeceraDeCanalNadaSeRestringeNiSeAgrega() throws Exception {
        MvcResult r = login("canal.operador", Acceso.CREDENCIAL, "navegador", null).andExpect(status().isOk())
                .andReturn();
        assertThat(decodificador.decode(token(r)).getClaims()).doesNotContainKey("can");
    }

    @Test
    void renovarConElCanalEquivocadoNoGastaLaCookie() throws Exception {
        MvcResult ingreso = login("canal.admin", null, "navegador", "admin").andReturn();
        String cookie = valorDe(ingreso);
        // Cada canal lee su propia cookie: por el de terminales la del panel ni se mira (401, no se gasta).
        renovar(cookie, "terminal").andExpect(status().isUnauthorized());
        MvcResult renovada = renovar(cookie, "admin").andExpect(status().isOk()).andReturn();
        assertThat(decodificador.decode(token(renovada)).getClaimAsString("can")).isEqualTo("admin");
    }

    private ResultActions renovar(String cookie, String canal) throws Exception {
        return mvc.perform(post("/api/v1/auth/renovar-sesion").cookie(new Cookie(COOKIE, cookie))
                .header(CLIENTE, "navegador").header(CANAL, canal));
    }

    private ResultActions login(String username, String credencial, String cliente, String canal) throws Exception {
        String terminal = credencial == null ? "" : ",\"terminal\":\"" + credencial + "\"";
        var peticion = post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + CLAVE + "\"" + terminal + "}");
        if (cliente != null) {
            peticion.header(CLIENTE, cliente);
        }
        if (canal != null) {
            peticion.header(CANAL, canal);
        }
        return mvc.perform(peticion);
    }

    private int crearUsuario(String username, String rol) {
        return jdbc.queryForObject("INSERT INTO usuario (username, password_hash, rol_id) "
                + "SELECT ?, ?, id FROM rol WHERE codigo = ? RETURNING id", Integer.class, username,
                passwordEncoder.encode(CLAVE), rol);
    }

    private static String token(MvcResult r) throws Exception {
        return JsonPath.read(r.getResponse().getContentAsString(), "$.token");
    }

    private static String valorDe(MvcResult r) {
        String setCookie = r.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).startsWith(COOKIE + "=");
        return setCookie.substring(COOKIE.length() + 1, setCookie.indexOf(';'));
    }
}
