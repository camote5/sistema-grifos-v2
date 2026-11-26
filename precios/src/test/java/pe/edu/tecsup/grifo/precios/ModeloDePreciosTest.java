package pe.edu.tecsup.grifo.precios;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ModeloDePreciosTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void la_migracion_crea_las_tablas_y_los_datos_iniciales() {
        assertThat(jdbc.queryForList("SELECT codigo FROM sede ORDER BY codigo", String.class))
                .containsExactly("E01", "E02");
        assertThat(jdbc.queryForObject("SELECT modo FROM producto WHERE codigo = 'GNV'", String.class))
                .isEqualTo("MANUAL");
        assertThat(jdbc.queryForObject("SELECT columna FROM fuente_producto f JOIN producto p ON p.id = f.producto_id"
                + " WHERE p.codigo = 'DIESEL_B5_S50'", String.class)).isEqualTo("DIESEL B5 UV S-50");
        assertThat(jdbc.queryForObject("SELECT margen FROM parametro pa JOIN sede s ON s.id = pa.sede_id"
                + " JOIN producto p ON p.id = pa.producto_id WHERE s.codigo = 'E02' AND p.codigo = 'GASOHOL_REGULAR'",
                BigDecimal.class)).isEqualByComparingTo("1.50");
        assertThat(jdbc.queryForObject("SELECT valor FROM ajuste WHERE clave = 'kg_por_galon'", BigDecimal.class))
                .isEqualByComparingTo("2.0400");
    }

    @Test
    void readiness_responde(@Autowired MockMvc mvc) throws Exception {
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
    }
}
