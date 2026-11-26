package pe.edu.tecsup.grifo.precios.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import pe.edu.tecsup.grifo.precios.fuentes.RecolectorPetroperu;
import pe.edu.tecsup.grifo.precios.fuentes.ResultadoRevision;
import pe.edu.tecsup.grifo.precios.fuentes.Revision;

class FuentesControllerTest extends PruebaWeb {

    @MockitoBean RecolectorPetroperu recolector;

    @Test
    void fuentes_muestra_la_ultima_lista_y_senales() throws Exception {
        jdbc.update("INSERT INTO senal (tipo, valor, fuente, fecha_dato, leida_en) VALUES"
                + " ('TC_VENTA', 3.44971428571429, 'BCRP', now(), now() - interval '95 minutes')");
        mvc.perform(get("/api/v1/fuentes").header("Authorization", admin()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ultimaLista.numero").value("COMB-84-2026"))
                .andExpect(jsonPath("$.ultimaLista.estado").value("LEIDA"))
                .andExpect(jsonPath("$.ultimaLista.vigenteDesde").value("2026-11-25T00:00:00-05:00"))
                .andExpect(jsonPath("$.senales", hasSize(1)))
                .andExpect(jsonPath("$.senales[0].tipo").value("TC_VENTA"))
                .andExpect(jsonPath("$.senales[0].valor").value(3.44971428571429))
                .andExpect(jsonPath("$.senales[0].fuente").value("BCRP"))
                .andExpect(jsonPath("$.senales[0].antiguedadMinutos").value(org.hamcrest.Matchers.greaterThanOrEqualTo(90)));
    }

    @Test
    void sin_listas_ni_senales_responde_vacio() throws Exception {
        BaseDeListas.vaciar(jdbc);
        mvc.perform(get("/api/v1/fuentes").header("Authorization", dueno()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ultimaLista").doesNotExist())
                .andExpect(jsonPath("$.senales", hasSize(0)));
    }

    @Test
    void el_dueno_revisa_la_lista_ya_y_los_precios_salen_al_instante() throws Exception {
        BaseDeListas.vaciar(jdbc);
        Long lista = pe.edu.tecsup.grifo.precios.ListaDePrueba.cargarComb84(lector, listas, valores, tx);
        when(recolector.revisar()).thenReturn(new ResultadoRevision(Revision.NUEVA, lista));
        mvc.perform(post("/api/v1/fuentes/petroperu/revisar").header("Authorization", dueno()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value("NUEVA"))
                .andExpect(jsonPath("$.preciosPublicados").value(14));
        assertThat(contar("SELECT count(*) FROM precio_publicado")).isEqualTo(14);
    }

    @Test
    void revisar_sin_cambios_no_calcula_de_mas() throws Exception {
        when(recolector.revisar()).thenReturn(new ResultadoRevision(Revision.SIN_CAMBIOS, null));
        mvc.perform(post("/api/v1/fuentes/petroperu/revisar").header("Authorization", dueno()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.revision").value("SIN_CAMBIOS"))
                .andExpect(jsonPath("$.preciosPublicados").value(0));
        assertThat(contar("SELECT count(*) FROM precio_publicado")).isEqualTo(14);
    }

    @Test
    void el_admin_no_revisa() throws Exception {
        mvc.perform(post("/api/v1/fuentes/petroperu/revisar").header("Authorization", admin()))
                .andExpect(status().isForbidden());
    }
}
