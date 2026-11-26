package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

class LatidoYOrdenesTest extends PruebaCentral {

    private ResultActions latir(String sede, String clave, String cuerpo) throws Exception {
        return mvc.perform(post("/api/v1/celdas/latido").header(CELDA, sede).header(CLAVE, clave)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    private ResultActions bloquear(String sede, String cuerpo) throws Exception {
        return mvc.perform(post("/api/v1/sedes/" + sede + "/bloqueo").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo));
    }

    @Test
    void elLatidoGuardaLoQueLaCeldaInformaYLaSedeApareceEnLinea() throws Exception {
        String clave = sede("E01");
        latir("E01", clave, "{\"version\":1,\"versionApi\":\"3329f71\",\"ultimaVentaEn\":\"2026-11-26T10:15:00-05:00\","
                + "\"pendientesDeEnvio\":3,\"bloqueada\":false,\"numeroSerie\":1}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.sede.codigo").value("E01"))
                .andExpect(jsonPath("$.sede.numeroSerie").value(1))
                .andExpect(jsonPath("$.ordenes.length()").value(0));

        mvc.perform(get("/api/v1/sedes").header("Authorization", dueno())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].enLinea").value(true))
                .andExpect(jsonPath("$[0].versionApi").value("3329f71"))
                .andExpect(jsonPath("$[0].pendientesDeEnvio").value(3))
                .andExpect(jsonPath("$[0].ultimaVentaEn").value("2026-11-26T10:15:00-05:00"))
                .andExpect(jsonPath("$[0].alertas.length()").value(0));
    }

    @Test
    void unaClaveEquivocadaUnaSedeQueNoExisteOUnaSedeDadaDeBajaNoLaten() throws Exception {
        String clave = sede("E01");
        String otra = sede("E02");
        latir("E01", "mala", "{\"version\":1}").andExpect(status().isUnauthorized());
        latir("E01", otra, "{\"version\":1}").andExpect(status().isUnauthorized());   // la clave de otra sede
        latir("E09", clave, "{\"version\":1}").andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/celdas/latido").contentType(MediaType.APPLICATION_JSON).content("{\"version\":1}"))
                .andExpect(status().isUnauthorized());
        jdbc.update("UPDATE sede SET activa = false WHERE codigo = 'E01'");
        latir("E01", clave, "{\"version\":1}").andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sede WHERE ultimo_latido IS NOT NULL", Integer.class)).isZero();
    }

    @Test
    void unaSedeSinLatidoRecienteApareceSinConexionConSuAlerta() throws Exception {
        String clave = sede("E01");
        latir("E01", clave, "{\"version\":1}").andExpect(status().isOk());
        jdbc.update("UPDATE sede SET ultimo_latido = now() - interval '5 minutes'");

        mvc.perform(get("/api/v1/sedes/E01").header("Authorization", dueno())).andExpect(status().isOk())
                .andExpect(jsonPath("$.enLinea").value(false))
                .andExpect(jsonPath("$.alertas[0]").value("SIN_CONEXION"));
    }

    @Test
    void laCeldaQueInformaOtraSerieQueLaAsignadaDejaUnaAlerta() throws Exception {
        String clave = sede("E01");
        latir("E01", clave, "{\"version\":1,\"numeroSerie\":7}").andExpect(status().isOk());
        mvc.perform(get("/api/v1/sedes/E01").header("Authorization", dueno()))
                .andExpect(jsonPath("$.alertas[0]").value("SERIE_DISTINTA"));
    }

    @Test
    void elBloqueoDelDuenoViajaComoOrdenEnElSiguienteLatidoYSeCierraCuandoLaCeldaConfirma() throws Exception {
        String clave = sede("E01");
        bloquear("E01", "{\"bloquear\":true,\"motivo\":\"Fuga en la isla 2\"}").andExpect(status().isOk())
                .andExpect(jsonPath("$.bloqueada").value(true))
                .andExpect(jsonPath("$.bloqueoMotivo").value("Fuga en la isla 2"))
                .andExpect(jsonPath("$.ordenesPendientes").value(1))
                .andExpect(jsonPath("$.alertas[0]").value("SIN_CONEXION"));

        String cuerpo = latir("E01", clave, "{\"version\":1,\"bloqueada\":false}").andExpect(status().isOk())
                .andExpect(jsonPath("$.ordenes.length()").value(1))
                .andExpect(jsonPath("$.ordenes[0].tipo").value("BLOQUEAR"))
                .andExpect(jsonPath("$.ordenes[0].motivo").value("Fuga en la isla 2"))
                .andExpect(jsonPath("$.ordenes[0].creadaPor").value("dueno"))
                .andExpect(jsonPath("$.sede.bloqueada").value(true))
                .andReturn().getResponse().getContentAsString();
        long orden = json(cuerpo).get("ordenes").get(0).get("id").asLong();

        // mientras no confirme, se le vuelve a entregar
        latir("E01", clave, "{\"version\":1,\"bloqueada\":false}").andExpect(jsonPath("$.ordenes.length()").value(1));
        mvc.perform(get("/api/v1/sedes/E01").header("Authorization", dueno()))
                .andExpect(jsonPath("$.alertas[0]").value("BLOQUEO_SIN_APLICAR"));

        latir("E01", clave, "{\"version\":1,\"bloqueada\":true,\"confirmaciones\":[{\"orden\":" + orden
                + ",\"resultado\":\"OK\"}]}").andExpect(jsonPath("$.ordenes.length()").value(0));
        mvc.perform(get("/api/v1/sedes/E01").header("Authorization", dueno()))
                .andExpect(jsonPath("$.ordenesPendientes").value(0))
                .andExpect(jsonPath("$.bloqueadaInformada").value(true))
                .andExpect(jsonPath("$.alertas.length()").value(0));
        mvc.perform(get("/api/v1/sedes/E01/ordenes").header("Authorization", dueno())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].tipo").value("BLOQUEAR"))
                .andExpect(jsonPath("$[0].creadaPor").value("dueno"))
                .andExpect(jsonPath("$[0].resultado").value("OK"))
                .andExpect(jsonPath("$[0].confirmadaEn").isString());
    }

    @Test
    void bloquearExigeMotivoYDesbloquearNo() throws Exception {
        sede("E01");
        bloquear("E01", "{\"bloquear\":true}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Indica el motivo del bloqueo"));
        bloquear("E01", "{\"bloquear\":true,\"motivo\":\"Inspección\"}").andExpect(status().isOk());
        bloquear("E01", "{\"bloquear\":false}").andExpect(status().isOk())
                .andExpect(jsonPath("$.bloqueada").value(false))
                .andExpect(jsonPath("$.bloqueoMotivo").doesNotExist())
                .andExpect(jsonPath("$.ordenesPendientes").value(2));
        bloquear("E09", "{\"bloquear\":false}").andExpect(status().isNotFound());
    }

    @Test
    void aUnaSedeDadaDeBajaNoSeLeDanOrdenes() throws Exception {
        sede("E01");
        jdbc.update("UPDATE sede SET activa = false WHERE codigo = 'E01'");
        bloquear("E01", "{\"bloquear\":true,\"motivo\":\"Inspección\"}").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La sede E01 está dada de baja: no recibe órdenes"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orden", Integer.class)).isZero();
    }

    @Test
    void unResultadoOUnaVersionDemasiadoLargosSeRecortanEnVezDeRechazarElLatido() throws Exception {
        String clave = sede("E01");
        bloquear("E01", "{\"bloquear\":true,\"motivo\":\"Inspección\"}");
        long orden = jdbc.queryForObject("SELECT id FROM orden", Long.class);

        latir("E01", clave, "{\"version\":1,\"versionApi\":\"" + "v".repeat(90) + "\",\"confirmaciones\":[{\"orden\":"
                + orden + ",\"resultado\":\"ERROR: " + "x".repeat(400) + "\"}]}").andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT length(resultado) FROM orden", Integer.class)).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT length(version_api) FROM sede", Integer.class)).isEqualTo(60);
    }

    @Test
    void unaCeldaNoConfirmaLasOrdenesDeOtra() throws Exception {
        String uno = sede("E01");
        String dos = sede("E02");
        bloquear("E01", "{\"bloquear\":true,\"motivo\":\"Inspección\"}");
        long orden = jdbc.queryForObject("SELECT id FROM orden", Long.class);

        latir("E02", dos, "{\"version\":1,\"confirmaciones\":[{\"orden\":" + orden + ",\"resultado\":\"OK\"}]}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.ordenes.length()").value(0));
        latir("E01", uno, "{\"version\":1}").andExpect(jsonPath("$.ordenes.length()").value(1));
    }

    @Test
    void unLatidoDeUnaVersionMasNuevaConCamposDesconocidosSeAcepta() throws Exception {
        String clave = sede("E01");
        latir("E01", clave, "{\"version\":2,\"algoNuevo\":{\"x\":1},\"bloqueada\":false}").andExpect(status().isOk());
    }
}
