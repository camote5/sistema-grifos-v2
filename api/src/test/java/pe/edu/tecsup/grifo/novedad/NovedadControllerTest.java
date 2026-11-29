package pe.edu.tecsup.grifo.novedad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * GET /api/v1/novedades (docs/v2/backend.md 4.29): las posteriores a un número, en orden ascendente; sin número, las
 * últimas. Solo el administrador y el dueño. Usa el prefijo "o" y borra lo suyo al final.
 */
@SpringBootTest
@AutoConfigureMockMvc
class NovedadControllerTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private final List<Long> ids = new ArrayList<>();

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder, "o", false);
        for (int i = 1; i <= 8; i++) {
            ids.add(jdbc.queryForObject("INSERT INTO novedad (tipo, cuando, autor, datos) VALUES ('estacion_bloqueada',"
                    + " now(), 'o.admin', jsonb_build_object('motivo', ?::text)) RETURNING id", Long.class, "Motivo " + i));
        }
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM novedad WHERE id >= ?", ids.getFirst());
        e.limpiar(jdbc);
    }

    @Test
    void despuesDeUnNumeroDevuelveSoloLasSiguientesEnOrdenAscendente() throws Exception {
        String cuerpo = mvc.perform(get("/api/v1/novedades").param("despuesDe", String.valueOf(ids.get(4)))
                        .header("Authorization", "Bearer " + Escenario.entrar(mvc, "o.admin")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.novedades.length()").value(3))
                .andExpect(jsonPath("$.total").value(3))
                .andExpect(jsonPath("$.novedades[0].tipo").value("estacion_bloqueada"))
                .andExpect(jsonPath("$.novedades[0].autor").value("o.admin"))
                .andExpect(jsonPath("$.novedades[0].datos.motivo").value("Motivo 6"))
                .andExpect(jsonPath("$.novedades[0].cuando").exists())
                .andExpect(jsonPath("$.novedades[0].sede").value(org.hamcrest.Matchers.nullValue()))
                .andReturn().getResponse().getContentAsString();

        assertThat(numeros(cuerpo)).containsExactly(ids.get(5), ids.get(6), ids.get(7));
        assertThat(((Number) JsonPath.read(cuerpo, "$.ultimo")).longValue()).isEqualTo(ids.get(7));
    }

    @Test
    void sinDespuesDeDevuelveLasUltimas() throws Exception {
        String cuerpo = mvc.perform(get("/api/v1/novedades").param("limite", "3")
                        .header("Authorization", "Bearer " + Escenario.entrar(mvc, "o.dueno")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();

        assertThat(numeros(cuerpo)).containsExactly(ids.get(5), ids.get(6), ids.get(7));
        assertThat(((Number) JsonPath.read(cuerpo, "$.total")).longValue())
                .isEqualTo(jdbc.queryForObject("SELECT count(*) FROM novedad", Long.class));
        assertThat(((Number) JsonPath.read(cuerpo, "$.ultimo")).longValue()).isEqualTo(ids.get(7));
    }

    @Test
    void unLimiteFueraDeRangoEsUnError() throws Exception {
        String admin = Escenario.entrar(mvc, "o.admin");
        mvc.perform(get("/api/v1/novedades").param("limite", "0").header("Authorization", "Bearer " + admin))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/novedades").param("limite", "101").header("Authorization", "Bearer " + admin))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unOperadorNoLasVe() throws Exception {
        mvc.perform(get("/api/v1/novedades").header("Authorization", "Bearer " + Escenario.entrar(mvc, "o.operador")))
                .andExpect(status().isForbidden());
    }

    private static List<Long> numeros(String cuerpo) {
        List<Number> numeros = JsonPath.read(cuerpo, "$.novedades[*].numero");
        return numeros.stream().map(Number::longValue).toList();
    }
}
