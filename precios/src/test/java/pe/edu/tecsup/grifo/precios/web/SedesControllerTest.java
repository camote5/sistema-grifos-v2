package pe.edu.tecsup.grifo.precios.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

class SedesControllerTest extends PruebaWeb {

    @AfterEach
    void quitarLaSedeNueva() {
        jdbc.update("DELETE FROM evento_salida WHERE datos->>'sede' = 'E03'");
        jdbc.update("DELETE FROM precio_publicado WHERE sede_id IN (SELECT id FROM sede WHERE codigo = 'E03')");
        jdbc.update("DELETE FROM calculo WHERE sede_id IN (SELECT id FROM sede WHERE codigo = 'E03')");
        jdbc.update("DELETE FROM parametro WHERE sede_id IN (SELECT id FROM sede WHERE codigo = 'E03')");
        jdbc.update("DELETE FROM sede WHERE codigo = 'E03'");
    }

    @Test
    void el_dueno_lista_las_sedes() throws Exception {
        mvc.perform(get("/api/v1/sedes").header("Authorization", dueno()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].codigo").value("E01"))
                .andExpect(jsonPath("$[0].planta").value("CALLAO"))
                .andExpect(jsonPath("$[0].activa").value(true));
        mvc.perform(get("/api/v1/sedes").header("Authorization", admin())).andExpect(status().isForbidden());
    }

    @Test
    void una_sede_nueva_nace_con_parametros_y_recibe_sus_precios_al_instante() throws Exception {
        mvc.perform(post("/api/v1/sedes").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"codigo\":\"E03\",\"nombre\":\"Sede Sur\",\"planta\":\"CALLAO\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.codigo").value("E03"));
        assertThat(contar("SELECT count(*) FROM parametro pa JOIN sede s ON s.id = pa.sede_id WHERE s.codigo = 'E03'"))
                .isEqualTo(7);
        assertThat(publicado("E03", "GASOHOL_REGULAR")).isEqualByComparingTo("17.33");
        mvc.perform(post("/api/v1/sedes").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"codigo\":\"E03\",\"nombre\":\"Otra\",\"planta\":\"CALLAO\"}"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void el_dueno_cambia_nombre_planta_y_estado() throws Exception {
        mvc.perform(put("/api/v1/sedes/E02").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Sede Norte II\",\"planta\":\"CALLAO\",\"activa\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nombre").value("Sede Norte II"))
                .andExpect(jsonPath("$.activa").value(false));
        mvc.perform(put("/api/v1/sedes/E99").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"x\",\"planta\":\"CALLAO\",\"activa\":true}"))
                .andExpect(status().isNotFound());
        mvc.perform(put("/api/v1/sedes/E02").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"\",\"planta\":\"CALLAO\",\"activa\":true}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void m11_una_sede_nueva_recibe_tambien_el_calculo_de_la_lista_futura() throws Exception {
        Long futura = jdbc.queryForObject("INSERT INTO lista_petroperu (numero, url, vigente_desde, huella, estado)"
                + " VALUES ('COMB-85-2099', 'https://x/85.pdf', '2099-01-01T00:00:00-05:00', 'h85', 'LEIDA')"
                + " RETURNING id", Long.class);
        jdbc.update("INSERT INTO valor_lista (lista_id, tabla, planta, columna, valor)"
                + " SELECT ?, tabla, planta, columna, valor FROM valor_lista WHERE lista_id = ?", futura, listaId);
        servicio.calcularLista(futura);
        mvc.perform(post("/api/v1/sedes").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"codigo\":\"E03\",\"nombre\":\"Sede Sur\",\"planta\":\"CALLAO\"}"))
                .andExpect(status().isCreated());
        assertThat(publicado("E03", "GASOHOL_REGULAR")).isEqualByComparingTo("17.33");   // la que rige, al instante
        assertThat(contar("SELECT count(*) FROM calculo c JOIN sede s ON s.id = c.sede_id WHERE s.codigo = 'E03'"
                + " AND c.lista_id = " + futura + " AND c.resultado = 'PENDIENTE'")).isEqualTo(7);   // y la de mañana
    }

    @Test
    void m11_cambiar_la_planta_de_una_sede_recalcula_sus_precios() throws Exception {
        mvc.perform(put("/api/v1/sedes/E02").header("Authorization", dueno()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"nombre\":\"Sede Norte\",\"planta\":\"PISCO\",\"activa\":true}"))
                .andExpect(status().isOk());
        assertThat(publicado("E02", "GASOHOL_REGULAR")).isEqualByComparingTo("17.54");   // 15.8332 + 1.70
        assertThat(publicado("E01", "GASOHOL_REGULAR")).isEqualByComparingTo("17.33");
    }
}
