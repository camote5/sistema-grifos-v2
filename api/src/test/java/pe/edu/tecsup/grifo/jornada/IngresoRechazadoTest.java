package pe.edu.tecsup.grifo.jornada;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * El ingreso rechazado por sesión doble queda registrado aunque la petición termine en error
 * (anomalía de docs/v2/backend.md 4.14). Sin transacción de prueba: el registro va en una propia.
 */
@SpringBootTest
@AutoConfigureMockMvc
class IngresoRechazadoTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder, "r", false);
    }

    @AfterEach
    void limpiar() {
        e.limpiar(jdbc);
    }

    @Test
    void unaSesionDobleQuedaRegistradaComoIngresoRechazado() throws Exception {
        Escenario.entrar(mvc, "r.operador");
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"r.operador\",\"password\":\"" + Escenario.CLAVE
                                + "\",\"terminal\":\"credencial-terminal-de-playa-r\"}"))
                .andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("SELECT count(*) FROM ingreso_rechazado WHERE usuario_id = ? AND terminal_id = ?",
                Integer.class, e.operador, e.terminal)).isEqualTo(1);
    }

    /** El PIN es el ingreso de las terminales: su sesión doble responde 403 con el mensaje, no 500. */
    @Test
    void unaSesionDobleConPinRespondeElMensajeYQuedaRegistrada() throws Exception {
        jdbc.update("UPDATE usuario SET pin_hash = ? WHERE id = ?", passwordEncoder.encode("2580"), e.operador);
        String cuerpo = "{\"terminal\":\"credencial-terminal-de-playa-r\",\"usuarioId\":" + e.operador
                + ",\"pin\":\"2580\"}";
        mvc.perform(post("/api/v1/auth/login-pin").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isOk());
        mvc.perform(post("/api/v1/auth/login-pin").contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.startsWith(
                        "Tu cuenta ya tiene una sesión abierta en la terminal R-T1.")));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM ingreso_rechazado WHERE usuario_id = ?", Integer.class,
                e.operador)).isEqualTo(1);
    }
}
