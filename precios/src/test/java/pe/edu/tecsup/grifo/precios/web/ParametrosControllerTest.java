package pe.edu.tecsup.grifo.precios.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class ParametrosControllerTest extends PruebaWeb {

    static String cuerpo(String margen) {
        return "{\"flete\":0.20,\"margen\":" + margen + ",\"margenMinimo\":0.30,\"redondeo\":0.01,"
                + "\"maxCambio\":1.00,\"maxCambioDia\":1.50,\"maxSaltoLista\":12}";
    }

    @Test
    void el_admin_lee_pero_no_cambia_parametros() throws Exception {
        mvc.perform(get("/api/v1/parametros").header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(14)))
                .andExpect(jsonPath("$[?(@.sede=='E01' && @.producto=='GASOHOL_REGULAR')].margen").value(1.50));
        mvc.perform(put("/api/v1/parametros/E01/GASOHOL_REGULAR").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("1.80")))
                .andExpect(status().isForbidden());
        assertThat(contar("SELECT count(*) FROM parametro WHERE margen = 1.80")).isZero();
    }

    @Test
    void el_dueno_cambia_el_margen_y_se_recalcula() throws Exception {
        long antes = jdbc.queryForObject("SELECT max(version) FROM precio_publicado", Long.class);
        mvc.perform(put("/api/v1/parametros/E01/GASOHOL_REGULAR").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("1.80")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.margen").value(1.80))
                .andExpect(jsonPath("$.calculo.precio").value(17.63))
                .andExpect(jsonPath("$.calculo.resultado").value("PUBLICADO"));
        // nuevo cálculo y publicado al instante, con su evento para la API
        assertThat(jdbc.queryForObject("SELECT c.precio FROM calculo c JOIN sede s ON s.id = c.sede_id"
                + " JOIN producto p ON p.id = c.producto_id WHERE s.codigo = 'E01' AND p.codigo = 'GASOHOL_REGULAR'"
                + " ORDER BY c.id DESC LIMIT 1", java.math.BigDecimal.class)).isEqualByComparingTo("17.63");
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("17.63");
        assertThat(contar("SELECT count(*) FROM precio_publicado WHERE version > " + antes)).isEqualTo(1);
        assertThat(contar("SELECT count(*) FROM evento_salida WHERE version > " + antes + " AND enviado_en IS NULL"))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT actualizado_por FROM parametro pa JOIN sede s ON s.id = pa.sede_id"
                + " JOIN producto p ON p.id = pa.producto_id WHERE s.codigo = 'E01' AND p.codigo = 'GASOHOL_REGULAR'",
                Integer.class)).isEqualTo(7);
        // E02 no se tocó
        assertThat(publicado("E02", "GASOHOL_REGULAR")).isEqualByComparingTo("17.33");
    }

    @Test
    void un_cambio_que_el_revisor_retiene_no_se_publica_y_se_explica() throws Exception {
        mvc.perform(put("/api/v1/parametros/E01/GASOHOL_REGULAR").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("3.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.calculo.resultado").value("RETENIDO"))
                .andExpect(jsonPath("$.calculo.motivo").value(org.hamcrest.Matchers.containsString("Cambio")));
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("17.33");
        assertThat(contar("SELECT count(*) FROM precio_publicado")).isEqualTo(14);
    }

    @Test
    void valores_fuera_de_rango_son_400_y_no_cambian_nada() throws Exception {
        for (String margen : new String[] {"-1", "101"}) {
            mvc.perform(put("/api/v1/parametros/E01/GASOHOL_REGULAR").header("Authorization", dueno())
                    .contentType(MediaType.APPLICATION_JSON).content(cuerpo(margen)))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        }
        mvc.perform(put("/api/v1/parametros/E01/GASOHOL_REGULAR").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo("1.50").replace("\"flete\":0.20", "\"flete\":-0.01")))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/parametros/E01/GASOHOL_REGULAR").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo("1.50").replace("\"redondeo\":0.01", "\"redondeo\":0")))
                .andExpect(status().isBadRequest());
        assertThat(contar("SELECT count(*) FROM parametro WHERE margen = 1.50")).isEqualTo(14);
    }

    @Test
    void sede_o_combustible_sin_parametros_es_404() throws Exception {
        mvc.perform(put("/api/v1/parametros/E99/GASOHOL_REGULAR").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("1.80")))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/parametros/E01/GNV").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("1.80")))
                .andExpect(status().isNotFound());
    }

    @Test
    void m4_los_decimales_de_mas_son_400_y_no_un_500_ni_un_redondeo_silencioso() throws Exception {
        mvc.perform(put("/api/v1/parametros/E01/GASOHOL_REGULAR").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo("1.50").replace("\"redondeo\":0.01", "\"redondeo\":0.005")))
                .andExpect(status().isBadRequest());
        mvc.perform(put("/api/v1/parametros/E01/GASOHOL_REGULAR").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo("1.805")))
                .andExpect(status().isBadRequest());
        assertThat(contar("SELECT count(*) FROM parametro WHERE margen = 1.50")).isEqualTo(14);
    }
}
