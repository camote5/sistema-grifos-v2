package pe.edu.tecsup.grifo.precios.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class PreciosControllerTest extends PruebaWeb {

    @Test
    void el_servicio_lee_vigentes_desde_una_version() throws Exception {
        List<Long> versiones = jdbc.queryForList("SELECT version FROM precio_publicado ORDER BY version", Long.class);
        long corte = versiones.get(2);   // las 3 primeras ya las tiene la API
        mvc.perform(get("/api/v1/precios/vigentes").param("desdeVersion", String.valueOf(corte)).header(SERVICIO, CLAVE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(versiones.get(13)))
                .andExpect(jsonPath("$.precios", hasSize(11)))
                .andExpect(jsonPath("$.precios[0].version").value(versiones.get(3)))
                .andExpect(jsonPath("$.precios[10].version").value(versiones.get(13)));
        // al día: nada nuevo, pero la versión actual se informa
        mvc.perform(get("/api/v1/precios/vigentes").param("desdeVersion", String.valueOf(versiones.get(13)))
                .header(SERVICIO, CLAVE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(versiones.get(13)))
                .andExpect(jsonPath("$.precios", hasSize(0)));
    }

    @Test
    void con_una_version_cada_precio_trae_sede_producto_origen_y_hora_de_lima() throws Exception {
        mvc.perform(get("/api/v1/precios/vigentes").param("desdeVersion", "0").header(SERVICIO, CLAVE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.precios", hasSize(14)))
                .andExpect(jsonPath("$.precios[?(@.sede=='E01' && @.producto=='GASOHOL_REGULAR')].precio").value(17.33))
                .andExpect(jsonPath("$.precios[?(@.sede=='E01' && @.producto=='GASOHOL_REGULAR')].origen").value("AUTOMATICO"))
                .andExpect(jsonPath("$.precios[?(@.sede=='E01' && @.producto=='GASOHOL_REGULAR')].vigenteDesde")
                        .value("2026-11-25T00:00:00-05:00"));
    }

    @Test
    void sin_desdeVersion_cada_sede_y_producto_trae_solo_su_precio_actual() throws Exception {
        servicio.publicarManual("E01", "GNV", new java.math.BigDecimal("2.10"), 7);
        servicio.publicarManual("E01", "GNV", new java.math.BigDecimal("2.20"), 7);
        mvc.perform(get("/api/v1/precios/vigentes").header(SERVICIO, CLAVE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.precios", hasSize(15)))
                .andExpect(jsonPath("$.precios[?(@.sede=='E01' && @.producto=='GNV')].precio").value(2.20));
    }

    @Test
    void el_dueno_y_el_admin_leen_los_vigentes_de_una_sede() throws Exception {
        mvc.perform(get("/api/v1/precios/vigentes").param("sede", "E01").header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.precios", hasSize(7)))
                .andExpect(jsonPath("$.precios[?(@.sede=='E02')]").isEmpty());
        mvc.perform(get("/api/v1/precios/vigentes").param("sede", "E99").header("Authorization", dueno()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void el_dueno_publica_el_gnv() throws Exception {
        mvc.perform(post("/api/v1/precios/manual").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sede\":\"E01\",\"producto\":\"GNV\",\"precio\":2.10}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.precio").value(2.10))
                .andExpect(jsonPath("$.origen").value("MANUAL"))
                .andExpect(jsonPath("$.sede").value("E01"));
        assertThat(publicado("E01", "GNV")).isEqualByComparingTo("2.10");
        assertThat(contar("SELECT count(*) FROM precio_publicado WHERE origen = 'MANUAL' AND publicado_por = 7"))
                .isEqualTo(1);
        assertThat(contar("SELECT count(*) FROM evento_salida WHERE enviado_en IS NULL")).isEqualTo(15);
    }

    @Test
    void el_admin_no_publica_precios() throws Exception {
        mvc.perform(post("/api/v1/precios/manual").header("Authorization", admin())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sede\":\"E01\",\"producto\":\"GNV\",\"precio\":2.10}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void un_precio_negativo_es_400_en_rfc9457() throws Exception {
        mvc.perform(post("/api/v1/precios/manual").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sede\":\"E01\",\"producto\":\"GNV\",\"precio\":-2.10}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("precio")));
        assertThat(contar("SELECT count(*) FROM precio_publicado")).isEqualTo(14);
    }

    @Test
    void un_cuerpo_ilegible_o_sin_campos_es_400() throws Exception {
        mvc.perform(post("/api/v1/precios/manual").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content("{no es json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(post("/api/v1/precios/manual").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content("{\"precio\":2.10}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void un_combustible_automatico_no_se_publica_a_mano_y_una_sede_desconocida_es_404() throws Exception {
        mvc.perform(post("/api/v1/precios/manual").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sede\":\"E01\",\"producto\":\"GASOHOL_REGULAR\",\"precio\":2.10}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(post("/api/v1/precios/manual").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sede\":\"E99\",\"producto\":\"GNV\",\"precio\":2.10}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void m4_un_precio_manual_con_tres_decimales_es_400() throws Exception {
        mvc.perform(post("/api/v1/precios/manual").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sede\":\"E01\",\"producto\":\"GNV\",\"precio\":2.105}"))
                .andExpect(status().isBadRequest());
        assertThat(contar("SELECT count(*) FROM precio_publicado")).isEqualTo(14);
    }
}
