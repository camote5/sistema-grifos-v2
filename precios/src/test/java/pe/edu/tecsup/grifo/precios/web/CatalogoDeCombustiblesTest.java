package pe.edu.tecsup.grifo.precios.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** ms-precios identifica los combustibles por la clave del catálogo y publica los ocho. */
class CatalogoDeCombustiblesTest extends PruebaWeb {

    @Test
    void los_codigos_son_las_claves_del_catalogo() {
        assertThat(jdbc.queryForList("SELECT codigo FROM producto ORDER BY id", String.class)).containsExactly(
                "GLP", "GASOHOL_REGULAR", "GASOHOL_PREMIUM", "GNV", "DIESEL_B5_S50",
                "GASOLINA_REGULAR", "GASOLINA_PREMIUM", "DIESEL_B5_S50_ADITIVADO");
        assertThat(jdbc.queryForObject("SELECT nombre FROM producto WHERE codigo = 'DIESEL_B5_S50'", String.class))
                .isEqualTo("Diésel B5 S-50");
        assertThat(jdbc.queryForObject("SELECT nombre FROM producto WHERE codigo = 'GLP'", String.class))
                .isEqualTo("GLP vehicular");
        assertThat(contar("SELECT count(*) FROM parametro")).isEqualTo(14);   // 7 automáticos x 2 sedes
    }

    @Test
    void los_precios_ya_publicados_siguen_apuntando_a_su_producto() {
        // la migración renombra el código sin cambiar el id: lo publicado por el id sigue siendo del Regular
        Long id = jdbc.queryForObject("SELECT id FROM producto WHERE codigo = 'GASOHOL_REGULAR'", Long.class);
        assertThat(id).isEqualTo(2L);
        assertThat(contar("SELECT count(*) FROM precio_publicado WHERE producto_id = " + id)).isEqualTo(2);
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("17.33");
    }

    @Test
    void calcula_los_tres_nuevos_con_la_lista_comb_84() {
        assertThat(publicado("E01", "GASOLINA_REGULAR")).isEqualByComparingTo("16.53");
        assertThat(publicado("E01", "GASOLINA_PREMIUM")).isEqualByComparingTo("17.04");
        assertThat(publicado("E01", "DIESEL_B5_S50_ADITIVADO")).isEqualByComparingTo("21.81");
        assertThat(publicado("E01", "DIESEL_B5_S50_ADITIVADO")).isEqualByComparingTo(publicado("E01", "DIESEL_B5_S50"));
        assertThat(publicado("E02", "GASOLINA_REGULAR")).isEqualByComparingTo("16.53");
    }

    @Test
    void vigentes_entrega_la_clave() throws Exception {
        mvc.perform(get("/api/v1/precios/vigentes").param("desdeVersion", "0").header(SERVICIO, CLAVE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.precios", hasSize(14)))
                .andExpect(jsonPath("$.precios[?(@.sede=='E01' && @.producto=='GASOHOL_REGULAR')].precio")
                        .value(17.33));
        List<String> codigosViejos = List.of("001", "002", "003", "004", "005");
        assertThat(codigosViejos).allSatisfy(c -> assertThat(contar(
                "SELECT count(*) FROM producto WHERE codigo = '" + c + "'")).isZero());
    }

    @Test
    void los_parametros_se_cambian_por_clave() throws Exception {
        mvc.perform(put("/api/v1/parametros/E01/DIESEL_B5_S50_ADITIVADO").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"flete\":0.20,\"margen\":2.30,\"margenMinimo\":0.30,\"redondeo\":0.01,"
                        + "\"maxCambio\":1.00,\"maxCambioDia\":1.50,\"maxSaltoLista\":12}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculo.precio").value(22.61));
        assertThat(publicado("E01", "DIESEL_B5_S50_ADITIVADO")).isEqualByComparingTo("22.61");
        assertThat(publicado("E01", "DIESEL_B5_S50")).isEqualByComparingTo("21.81");
    }
}
