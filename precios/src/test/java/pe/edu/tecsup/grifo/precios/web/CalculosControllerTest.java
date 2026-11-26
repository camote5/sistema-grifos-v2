package pe.edu.tecsup.grifo.precios.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class CalculosControllerTest extends PruebaWeb {

    Long retenido;

    /** Margen de 3.00: el precio sube 1.50 (más que el máximo de 1.00) y el revisor lo retiene. */
    @BeforeEach
    void unRetenido() {
        jdbc.update("UPDATE parametro SET margen = 3.00 WHERE sede_id = (SELECT id FROM sede WHERE codigo = 'E01')"
                + " AND producto_id = (SELECT id FROM producto WHERE codigo = 'GASOHOL_REGULAR')");
        servicio.recalcular("E01", "GASOHOL_REGULAR");
        retenido = jdbc.queryForObject("SELECT c.id FROM calculo c WHERE c.resultado = 'RETENIDO'", Long.class);
    }

    @Test
    void el_historial_se_filtra_por_sede_y_resultado_con_su_motivo() throws Exception {
        mvc.perform(get("/api/v1/calculos").param("sede", "E01").param("resultado", "RETENIDO")
                .header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].id").value(retenido))
                .andExpect(jsonPath("$[0].producto").value("GASOHOL_REGULAR"))
                .andExpect(jsonPath("$[0].precio").value(18.83))
                .andExpect(jsonPath("$[0].lista").value("COMB-84-2026"))
                .andExpect(jsonPath("$[0].motivo").value(org.hamcrest.Matchers.containsString("Cambio")));
        mvc.perform(get("/api/v1/calculos").param("resultado", "PUBLICADO").header("Authorization", dueno()))
                .andExpect(jsonPath("$", hasSize(14)));   // lo publicado queda; el recálculo es un cálculo nuevo
        mvc.perform(get("/api/v1/calculos").header("Authorization", dueno()))
                .andExpect(jsonPath("$", hasSize(15)));
    }

    @Test
    void un_filtro_desconocido_es_400() throws Exception {
        mvc.perform(get("/api/v1/calculos").param("resultado", "INVENTADO").header("Authorization", dueno()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void el_dueno_fuerza_un_retenido_con_motivo() throws Exception {
        mvc.perform(post("/api/v1/calculos/{id}/forzar", retenido).header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/calculos/{id}/forzar", retenido).header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"ab\"}"))
                .andExpect(status().isBadRequest());
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("17.33");

        mvc.perform(post("/api/v1/calculos/{id}/forzar", retenido).header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Subida acordada con el dueño\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.origen").value("FORZADO"))
                .andExpect(jsonPath("$.precio").value(18.83))
                .andExpect(jsonPath("$.sede").value("E01"));
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("18.83");
        assertThat(jdbc.queryForObject("SELECT publicado_por FROM precio_publicado WHERE origen = 'FORZADO'",
                Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT motivo FROM precio_publicado WHERE origen = 'FORZADO'", String.class))
                .isEqualTo("Subida acordada con el dueño");
    }

    @Test
    void el_admin_no_fuerza() throws Exception {
        mvc.perform(post("/api/v1/calculos/{id}/forzar", retenido).header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Subida acordada\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void forzar_lo_que_no_esta_retenido_es_422_y_lo_que_no_existe_404() throws Exception {
        Long publicadoId = jdbc.queryForObject("SELECT id FROM calculo WHERE resultado = 'PUBLICADO' LIMIT 1",
                Long.class);
        mvc.perform(post("/api/v1/calculos/{id}/forzar", publicadoId).header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Subida acordada\"}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(post("/api/v1/calculos/{id}/forzar", 999999).header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"Subida acordada\"}"))
                .andExpect(status().isNotFound());
    }
}
