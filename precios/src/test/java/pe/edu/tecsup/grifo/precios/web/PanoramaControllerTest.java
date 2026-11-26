package pe.edu.tecsup.grifo.precios.web;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import pe.edu.tecsup.grifo.precios.TokensDePrueba;

/** El panorama por la ruta interna (clave de servicio) y la del dueño. */
class PanoramaControllerTest extends PruebaWeb {

    @Test
    void la_ruta_interna_responde_el_panorama_con_la_clave_de_servicio() throws Exception {
        OffsetDateTime ahora = OffsetDateTime.now();
        jdbc.update("INSERT INTO senal (tipo, valor, fuente, fecha_dato, leida_en) VALUES ('BRENT', 90, 'P', ?, ?)",
                ahora.minusDays(3), ahora.minusDays(3));
        jdbc.update("INSERT INTO senal (tipo, valor, fuente, fecha_dato, leida_en) VALUES ('BRENT', 95.4, 'P', ?, ?)",
                ahora.minusMinutes(5), ahora.minusMinutes(5));
        mvc.perform(get("/api/v1/interno/panorama").header(SERVICIO, CLAVE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.generadoEn").isNotEmpty())
                .andExpect(jsonPath("$.senales[0].tipo").value("BRENT"))
                .andExpect(jsonPath("$.senales[0].variacionPct").value(6.0))
                .andExpect(jsonPath("$.senales[0].vigente").value(true))
                .andExpect(jsonPath("$.pronostico.resultado").exists())
                .andExpect(jsonPath("$.pronostico.condiciones.length()").value(3))
                .andExpect(jsonPath("$.alertas").isArray());
    }

    @Test
    void el_dueno_lo_ve_por_su_ruta() throws Exception {
        mvc.perform(get("/api/v1/panorama").header("Authorization", dueno()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pronostico.resultado").value("NO_ESTIMABLE"))
                .andExpect(jsonPath("$.pronostico.aciertoPct").doesNotExist());
    }

    @Test
    void los_retenidos_de_la_intervencion_salen_como_alertas() throws Exception {
        jdbc.update("UPDATE parametro SET margen = 3.00 WHERE sede_id = (SELECT id FROM sede WHERE codigo = 'E01')"
                + " AND producto_id = (SELECT id FROM producto WHERE codigo = 'GASOHOL_REGULAR')");
        servicio.recalcular("E01", "GASOHOL_REGULAR");
        servicio.publicarPendientes();
        mvc.perform(get("/api/v1/interno/panorama").header(SERVICIO, CLAVE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.alertas[?(@.tipo=='CALCULO_RETENIDO')].gravedad").value("ALTA"))
                .andExpect(jsonPath("$.alertas[?(@.tipo=='CALCULO_RETENIDO')].sede").value("E01"));
    }

    @Test
    void permisos_interno_solo_servicio_y_dueno_solo_dueno() throws Exception {
        mvc.perform(get("/api/v1/interno/panorama")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/interno/panorama").header(SERVICIO, "otra")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/interno/panorama").header("Authorization", dueno())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/panorama")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/panorama").header(SERVICIO, CLAVE)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/panorama").header("Authorization", admin())).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/panorama").header("Authorization", "Bearer " + TokensDePrueba.token("OPERADOR", 9)))
                .andExpect(status().isForbidden());
    }
}
