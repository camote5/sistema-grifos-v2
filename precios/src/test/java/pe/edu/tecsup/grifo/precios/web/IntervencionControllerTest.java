package pe.edu.tecsup.grifo.precios.web;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/** I7(c): qué combustibles por sede «requieren intervención» y qué precios de emergencia están en vigor. */
class IntervencionControllerTest extends PruebaWeb {

    private void retener() {
        jdbc.update("UPDATE parametro SET margen = 3.00 WHERE sede_id = (SELECT id FROM sede WHERE codigo = 'E01')"
                + " AND producto_id = (SELECT id FROM producto WHERE codigo = 'GASOHOL_REGULAR')");
        servicio.recalcular("E01", "GASOHOL_REGULAR");
        servicio.publicarPendientes();
    }

    @Test
    void sin_problemas_no_hay_nada_que_atender() throws Exception {
        mvc.perform(get("/api/v1/intervencion").header("Authorization", dueno()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requieren", hasSize(0)))
                .andExpect(jsonPath("$.emergencias", hasSize(0)));
    }

    @Test
    void un_calculo_retenido_aparece_con_su_motivo_y_desde_cuando() throws Exception {
        retener();
        mvc.perform(get("/api/v1/intervencion").header("Authorization", dueno()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requieren", hasSize(1)))
                .andExpect(jsonPath("$.requieren[0].tipo").value("CALCULO_RETENIDO"))
                .andExpect(jsonPath("$.requieren[0].sede").value("E01"))
                .andExpect(jsonPath("$.requieren[0].producto").value("GASOHOL_REGULAR"))
                .andExpect(jsonPath("$.requieren[0].precioCalculado").value(18.83))
                .andExpect(jsonPath("$.requieren[0].precioPublicado").value(17.33))
                .andExpect(jsonPath("$.requieren[0].motivo").value(org.hamcrest.Matchers.containsString("Cambio por publicación")))
                .andExpect(jsonPath("$.requieren[0].desde").isNotEmpty())
                .andExpect(jsonPath("$.requieren[0].calculoId").isNumber());
    }

    @Test
    void una_lista_ilegible_por_mas_de_una_hora_requiere_intervencion_pero_una_reciente_no() throws Exception {
        jdbc.update("INSERT INTO lista_petroperu (url, huella, estado, leida_en, ilegible_desde)"
                + " VALUES ('https://prueba/rota.pdf', 'h-rota', 'ILEGIBLE', now(), now() - interval '5 minutes')");
        mvc.perform(get("/api/v1/intervencion").header("Authorization", dueno()))
                .andExpect(jsonPath("$.requieren", hasSize(0)));
        jdbc.update("UPDATE lista_petroperu SET ilegible_desde = now() - interval '3 hours' WHERE estado = 'ILEGIBLE'");
        mvc.perform(get("/api/v1/intervencion").header("Authorization", dueno()))
                .andExpect(jsonPath("$.requieren", hasSize(1)))
                .andExpect(jsonPath("$.requieren[0].tipo").value("LISTA_ILEGIBLE"))
                .andExpect(jsonPath("$.requieren[0].url").value("https://prueba/rota.pdf"))
                .andExpect(jsonPath("$.requieren[0].desde").isNotEmpty());
        // una lista leída después la deja atrás: ya hay salida automática
        jdbc.update("INSERT INTO lista_petroperu (numero, url, vigente_desde, huella, estado, leida_en)"
                + " VALUES ('COMB-99-2026', 'https://prueba/ok.pdf', now(), 'h-ok', 'LEIDA', now() + interval '1 second')");
        mvc.perform(get("/api/v1/intervencion").header("Authorization", dueno()))
                .andExpect(jsonPath("$.requieren", hasSize(0)));
    }

    @Test
    void con_un_precio_de_emergencia_el_combustible_pasa_a_la_lista_de_emergencias() throws Exception {
        retener();
        mvc.perform(post("/api/v1/precios/emergencia").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"sede\":\"E01\",\"producto\":\"GASOHOL_REGULAR\",\"precio\":18.00,\"motivo\":\"Sin lista, fijado por el dueño\"}"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/v1/intervencion").header("Authorization", dueno()))
                .andExpect(jsonPath("$.requieren", hasSize(0)))
                .andExpect(jsonPath("$.emergencias", hasSize(1)))
                .andExpect(jsonPath("$.emergencias[0].sede").value("E01"))
                .andExpect(jsonPath("$.emergencias[0].producto").value("GASOHOL_REGULAR"))
                .andExpect(jsonPath("$.emergencias[0].precio").value(18.00))
                .andExpect(jsonPath("$.emergencias[0].precioAnterior").value(17.33))
                .andExpect(jsonPath("$.emergencias[0].motivo").value("Sin lista, fijado por el dueño"))
                .andExpect(jsonPath("$.emergencias[0].desde").isNotEmpty())
                .andExpect(jsonPath("$.emergencias[0].usuario").value(7));
    }

    @Test
    void es_solo_del_dueno() throws Exception {
        mvc.perform(get("/api/v1/intervencion").header("Authorization", admin())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/intervencion").header(SERVICIO, CLAVE)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/intervencion")).andExpect(status().isUnauthorized());
    }
}
