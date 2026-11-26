package pe.edu.tecsup.grifo.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import jakarta.servlet.http.Cookie;
import java.util.List;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import pe.edu.tecsup.grifo.prueba.Acceso;

/**
 * Sufijo de cookies (docs/v2/backend.md 4.19): dos celdas bajo el mismo nombre de host (puertos distintos) comparten
 * cookies en el navegador. Con grifo.cookies.sufijo cada celda emite y lee las suyas, y la de otra celda se ignora.
 */
@SpringBootTest(properties = "grifo.cookies.sufijo=_e02")
@AutoConfigureMockMvc
class SufijoDeCookiesTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String CLIENTE = "X-Grifo-Cliente";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private CookiesDeSesion cookies;

    private int admin;

    @BeforeEach
    void preparar() {
        Acceso.terminal(jdbc);
        admin = jdbc.queryForObject("INSERT INTO usuario (username, password_hash, rol_id)"
                + " VALUES ('suf.admin', ?, (SELECT id FROM rol WHERE codigo = 'ADMIN')) RETURNING id", Integer.class,
                passwordEncoder.encode(CLAVE));
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM sesion_renovacion WHERE usuario_id = ?", admin);
        jdbc.update("DELETE FROM intento_login WHERE username = 'suf.admin'");
        jdbc.update("DELETE FROM usuario WHERE id = ?", admin);
    }

    private MvcResult ingresar() throws Exception {
        return mvc.perform(post("/api/v1/auth/login").header(CLIENTE, "navegador")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"suf.admin\",\"password\":\"" + CLAVE + "\"}"))
                .andExpect(status().isOk()).andReturn();
    }

    private static String valorDe(MvcResult respuesta, String nombre) {
        List<String> emitidas = respuesta.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
        return emitidas.stream().filter(c -> c.startsWith(nombre + "=")).findFirst().orElseThrow()
                .substring(nombre.length() + 1).split(";", 2)[0];
    }

    @Test
    void el_ingreso_emite_la_cookie_de_renovacion_con_sufijo() throws Exception {
        List<String> emitidas = ingresar().getResponse().getHeaders(HttpHeaders.SET_COOKIE);

        assertThat(emitidas).anyMatch(c -> c.startsWith("grifo_renovacion_e02="));
        assertThat(emitidas).noneMatch(c -> c.startsWith("grifo_renovacion="));
    }

    @Test
    void renovar_lee_la_cookie_con_sufijo() throws Exception {
        String valor = valorDe(ingresar(), "grifo_renovacion_e02");

        mvc.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador")
                .cookie(new Cookie("grifo_renovacion_e02", valor))).andExpect(status().isOk());
    }

    @Test
    void una_cookie_sin_sufijo_se_ignora() throws Exception {
        String valor = valorDe(ingresar(), "grifo_renovacion_e02");

        // la misma credencial bajo el nombre de otra celda: esta celda no la lee
        mvc.perform(post("/api/v1/auth/renovar-sesion").header(CLIENTE, "navegador")
                .cookie(new Cookie("grifo_renovacion", valor))).andExpect(status().isUnauthorized());
    }

    @Test
    void salir_borra_la_cookie_con_sufijo() throws Exception {
        MvcResult ingreso = ingresar();
        String valor = valorDe(ingreso, "grifo_renovacion_e02");
        String token = com.jayway.jsonpath.JsonPath.read(ingreso.getResponse().getContentAsString(), "$.token");

        List<String> emitidas = mvc.perform(post("/api/v1/auth/salir").header(CLIENTE, "navegador")
                        .header("Authorization", "Bearer " + token).cookie(new Cookie("grifo_renovacion_e02", valor)))
                .andReturn().getResponse().getHeaders(HttpHeaders.SET_COOKIE);

        assertThat(emitidas).anyMatch(c -> c.startsWith("grifo_renovacion_e02=;") && c.contains("Max-Age=0"));
    }

    @Test
    void la_cookie_de_terminal_y_la_de_activacion_llevan_sufijo() {
        assertThat(cookies.terminal("x").getName()).isEqualTo("grifo_terminal_e02");
        assertThat(cookies.activacion("x", java.time.Duration.ofMinutes(5)).getName()).isEqualTo("grifo_activacion_e02");
        assertThat(cookies.renovacion("terminal", "x", java.time.Duration.ofMinutes(5)).getName())
                .isEqualTo("grifo_renovacion_terminal_e02");
    }

    @Test
    void un_sufijo_con_espacios_no_se_acepta() {
        // @CookieValue lee el valor tal cual: recortarlo solo al emitir dejaría dos nombres distintos
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new CookiesDeSesion(true, "_e02 "))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("GRIFO_COOKIES_SUFIJO");
    }

    @Test
    void el_equipo_se_reconoce_por_su_cookie_con_sufijo() throws Exception {
        mvc.perform(post("/api/v1/auth/terminal/equipo").header(CLIENTE, "navegador")
                .contentType(MediaType.APPLICATION_JSON).content("{}")
                .cookie(new Cookie("grifo_terminal_e02", Acceso.CREDENCIAL))).andExpect(status().isOk());

        // la cookie de terminal de otra celda (sin sufijo) no cuenta: falta la credencial
        mvc.perform(post("/api/v1/auth/terminal/equipo").header(CLIENTE, "navegador")
                .contentType(MediaType.APPLICATION_JSON).content("{}")
                .cookie(new Cookie("grifo_terminal", Acceso.CREDENCIAL))).andExpect(status().isBadRequest());
    }
}
