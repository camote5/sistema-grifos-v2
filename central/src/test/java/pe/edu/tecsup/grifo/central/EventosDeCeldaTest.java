package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/** El centro recibe lo que pasó en cada sede y lo guarda en el modelo consolidado, con la sede en cada fila. */
class EventosDeCeldaTest extends PruebaCentral {

    private static final String VENTA = "{\"tabla\":\"venta\",\"id\":501,\"datos\":{\"id\":501,\"turno_caja_id\":7,"
            + "\"terminal_id\":3,\"fecha_hora\":\"2026-11-26T10:15:00-05:00\",\"estado\":\"VIGENTE\",\"subtotal\":139.83,"
            + "\"igv\":25.17,\"total\":165.00,"
            + "\"detalles\":[{\"venta_id\":501,\"producto_id\":2,\"despacho_id\":900,\"cantidad\":10.000,\"importe\":165.00}],"
            + "\"pagos\":[{\"venta_id\":501,\"medio_pago\":\"EFECTIVO\",\"monto\":100.00},"
            + "{\"venta_id\":501,\"medio_pago\":\"TARJETA\",\"monto\":65.00}],"
            + "\"despachos\":[{\"id\":900,\"manguera_id\":4}]}}";

    private String e01;
    private String e02;

    @BeforeEach
    void dosSedes() throws Exception {
        e01 = sede("E01");
        e02 = sede("E02");
    }

    private ResultActions enviar(String sede, String clave, long lote, String filas) throws Exception {
        return mvc.perform(post("/api/v1/celdas/eventos").header(CELDA, sede).header(CLAVE, clave)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":1,\"lote\":" + lote + ",\"filas\":[" + filas + "]}"));
    }

    private int contar(String tabla, String sede) {
        return jdbc.queryForObject("SELECT count(*) FROM consolidado." + tabla + " t JOIN sede s ON s.id = t.sede_id"
                + " WHERE s.codigo = ?", Integer.class, sede);
    }

    @Test
    void unaVentaLlegaConSusDetallesSusPagosYSusDespachosMarcadosConLaSede() throws Exception {
        enviar("E01", e01, 1, VENTA).andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.recibidas").value(1))
                .andExpect(jsonPath("$.ignoradas").value(0));

        assertThat(contar("venta", "E01")).isEqualTo(1);
        assertThat(contar("venta_detalle", "E01")).isEqualTo(1);
        assertThat(contar("pago_venta", "E01")).isEqualTo(2);
        assertThat(contar("despacho", "E01")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT total FROM consolidado.venta WHERE id = 501", BigDecimal.class))
                .isEqualByComparingTo("165.00");
        assertThat(jdbc.queryForObject("SELECT to_char(fecha_hora AT TIME ZONE 'America/Lima', 'YYYY-MM-DD HH24:MI')"
                + " FROM consolidado.venta WHERE id = 501", String.class)).isEqualTo("2026-11-26 10:15");
    }

    @Test
    void elDespachoDeUnaSedeSinActualizarEntraSinTanqueYElCompletoLoRellenaAlReenviarse() throws Exception {
        enviar("E01", e01, 1, VENTA).andExpect(status().isOk());
        var viejo = jdbc.queryForMap("SELECT manguera_id, tanque_id, galones, fecha_hora FROM consolidado.despacho WHERE id = 900");
        assertThat(viejo.get("manguera_id")).isEqualTo(4L);
        assertThat(viejo.get("tanque_id")).isNull();
        assertThat(viejo.get("galones")).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM analitica.despacho_de_tanque", Integer.class)).isZero();

        enviar("E01", e01, 2, VENTA.replace("{\"id\":900,\"manguera_id\":4}", "{\"id\":900,\"manguera_id\":4,"
                + "\"tanque_id\":2,\"galones\":10.000,\"fecha_hora\":\"2026-11-26T10:14:30-05:00\"}")).andExpect(status().isOk());
        var completo = jdbc.queryForMap("SELECT tanque_id, galones, to_char(fecha_hora AT TIME ZONE 'America/Lima',"
                + " 'YYYY-MM-DD HH24:MI:SS') AS hora FROM consolidado.despacho WHERE id = 900");
        assertThat(completo.get("tanque_id")).isEqualTo(2L);
        assertThat((BigDecimal) completo.get("galones")).isEqualByComparingTo("10.000");
        assertThat(completo.get("hora")).isEqualTo("2026-11-26 10:14:30");
        assertThat(contar("despacho", "E01")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM analitica.despacho_de_tanque", Integer.class)).isEqualTo(1);
    }

    @Test
    void reenviarLoMismoNoDuplicaYUnCambioReemplazaLaFilaYSusHijos() throws Exception {
        enviar("E01", e01, 1, VENTA);
        enviar("E01", e01, 1, VENTA).andExpect(status().isOk());
        assertThat(contar("venta", "E01")).isEqualTo(1);
        assertThat(contar("pago_venta", "E01")).isEqualTo(2);

        // la venta se anuló y ahora tiene un solo pago
        enviar("E01", e01, 2, VENTA.replace("VIGENTE", "ANULADA").replace(",{\"venta_id\":501,\"medio_pago\":\"TARJETA\","
                + "\"monto\":65.00}", "")).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT estado FROM consolidado.venta WHERE id = 501", String.class))
                .isEqualTo("ANULADA");
        assertThat(contar("pago_venta", "E01")).isEqualTo(1);
    }

    @Test
    void laVentaConfirmadaComoOtraLlegaMarcadaYSeVeEnLaAnalitica() throws Exception {
        enviar("E01", e01, 1, VENTA.replace("\"total\":165.00,", "\"total\":165.00,\"confirmo_parecida\":true,"))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT confirmo_parecida FROM consolidado.venta WHERE id = 501", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT confirmo_parecida FROM analitica.venta WHERE id % 1000000000000 = 501",
                Boolean.class)).isTrue();
    }

    @Test
    void laVentaDeUnaSedeSinElCampoNuevoQuedaSinConfirmar() throws Exception {
        enviar("E01", e01, 1, VENTA).andExpect(status().isOk()).andExpect(jsonPath("$.recibidas").value(1));

        assertThat(jdbc.queryForObject("SELECT confirmo_parecida FROM consolidado.venta WHERE id = 501", Boolean.class)).isFalse();
        assertThat(jdbc.queryForObject("SELECT confirmo_parecida FROM analitica.venta WHERE id % 1000000000000 = 501",
                Boolean.class)).isFalse();
    }

    @Test
    void dosSedesConLosMismosIdsNoSePisan() throws Exception {
        enviar("E01", e01, 1, VENTA);
        enviar("E02", e02, 1, VENTA.replace("165.00,\"detalles\"", "99.00,\"detalles\""));

        assertThat(contar("venta", "E01")).isEqualTo(1);
        assertThat(contar("venta", "E02")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT v.total FROM consolidado.venta v JOIN sede s ON s.id = v.sede_id"
                + " WHERE s.codigo = 'E02'", BigDecimal.class)).isEqualByComparingTo("99.00");
        assertThat(jdbc.queryForObject("SELECT v.total FROM consolidado.venta v JOIN sede s ON s.id = v.sede_id"
                + " WHERE s.codigo = 'E01'", BigDecimal.class)).isEqualByComparingTo("165.00");
    }

    @Test
    void laSedeEsLaDeLaClaveAunqueLosDatosDiganOtraCosa() throws Exception {
        Short otra = jdbc.queryForObject("SELECT id FROM sede WHERE codigo = 'E02'", Short.class);
        enviar("E01", e01, 1, "{\"tabla\":\"producto\",\"id\":2,\"datos\":{\"id\":2,\"sede_id\":" + otra
                + ",\"codigo\":\"001\",\"nombre\":\"GLP\",\"unidad\":\"L\",\"combustible_clave\":\"GLP\"}}")
                .andExpect(status().isOk());

        assertThat(contar("producto", "E01")).isEqualTo(1);
        assertThat(contar("producto", "E02")).isZero();
    }

    @Test
    void unaFilaBorradaDesapareceConSusHijos() throws Exception {
        enviar("E01", e01, 1, VENTA + ",{\"tabla\":\"isla\",\"id\":9,\"datos\":{\"id\":9,\"estacion_id\":1,\"codigo\":\"I9\"}}");
        enviar("E01", e01, 2, "{\"tabla\":\"isla\",\"id\":9,\"borrada\":true},{\"tabla\":\"venta\",\"id\":501,\"borrada\":true}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.recibidas").value(2));

        assertThat(contar("isla", "E01")).isZero();
        assertThat(contar("venta", "E01")).isZero();
        assertThat(contar("venta_detalle", "E01")).isZero();
        assertThat(contar("pago_venta", "E01")).isZero();
    }

    @Test
    void unaTablaQueEstaVersionNoConoceSeIgnoraSinRechazarElLote() throws Exception {
        enviar("E01", e01, 1, "{\"tabla\":\"algo_nuevo\",\"id\":1,\"datos\":{\"id\":1}},"
                + "{\"tabla\":\"turno\",\"id\":1,\"datos\":{\"id\":1,\"nombre\":\"Mañana\",\"campo_nuevo\":true}}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recibidas").value(1))
                .andExpect(jsonPath("$.ignoradas").value(1));
        assertThat(contar("turno", "E01")).isEqualTo(1);
    }

    @Test
    void elStockDeUnTanqueSeGuardaConSuHora() throws Exception {
        enviar("E01", e01, 1, "{\"tabla\":\"tanque\",\"id\":4,\"datos\":{\"id\":4,\"estacion_id\":1,\"codigo\":\"TQ-1\","
                + "\"producto_id\":2,\"capacidad_gal\":10000,\"nivel_minimo_gal\":1500,\"nivel_critico_gal\":500,"
                + "\"activo\":true,\"stock_gal\":7420.500,\"porcentaje\":74.2,\"nivel\":\"NORMAL\","
                + "\"stock_en\":\"2026-11-26T11:00:00-05:00\"}}").andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT stock_gal FROM consolidado.tanque WHERE id = 4", BigDecimal.class))
                .isEqualByComparingTo("7420.5");
    }

    @Test
    void unLoteMalFormadoSeRechazaEnteroYUnaClaveMalaNoEntra() throws Exception {
        enviar("E01", e01, 1, VENTA + ",{\"tabla\":\"isla\",\"datos\":{\"codigo\":\"sin id\"}}")
                .andExpect(status().isBadRequest());
        assertThat(contar("venta", "E01")).isZero();
        enviar("E01", "mala", 1, VENTA).andExpect(status().isUnauthorized());
        enviar("E01", e01, 1, "{\"tabla\":\"venta\",\"id\":1,\"datos\":{\"id\":1,\"total\":\"no es un número\"}}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void recibirUnLoteNoPisaLoQueElDuenoCambioEnLaSedeMientrasTanto() throws Exception {
        // el lote solo toca sus contadores: no reescribe el resto de la fila de la sede con valores viejos
        mvc.perform(post("/api/v1/sedes/E01/bloqueo").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON).content("{\"bloquear\":true,\"motivo\":\"Inspección\"}"));
        enviar("E01", e01, 3, VENTA).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT bloqueada FROM sede WHERE codigo = 'E01'", Boolean.class)).isTrue();
        // y la sentencia que guarda la sede no lleva columnas ajenas (ver Consolidado.recibir)
        assertThat(pe.edu.tecsup.grifo.central.consolidado.Consolidado.ANOTAR_LOTE).doesNotContain("bloqueada", "clave_hash");
    }

    @Test
    void elDuenoVeCuandoSincronizoCadaSedeYCuantoTieneElCentro() throws Exception {
        enviar("E01", e01, 7, VENTA);

        mvc.perform(get("/api/v1/sedes/E01/sincronizacion").header("Authorization", dueno())).andExpect(status().isOk())
                .andExpect(jsonPath("$.ultimoLote").value(7))
                .andExpect(jsonPath("$.ultimoLoteEn").isString())
                .andExpect(jsonPath("$.filas.venta").value(1))
                .andExpect(jsonPath("$.filas.pago_venta").value(2))
                .andExpect(jsonPath("$.filas.comprobante").value(0));
        mvc.perform(get("/api/v1/sedes/E02/sincronizacion").header("Authorization", dueno()))
                .andExpect(jsonPath("$.ultimoLote").doesNotExist())
                .andExpect(jsonPath("$.filas.venta").value(0));
        mvc.perform(get("/api/v1/sedes/E01/sincronizacion").header(CELDA, "E01").header(CLAVE, e01))
                .andExpect(status().isForbidden());
    }

    @Test
    void unaSedeConEnviosPendientesHaceRatoTieneLaAlertaDeSincronizacionAtrasada() throws Exception {
        mvc.perform(post("/api/v1/celdas/latido").header(CELDA, "E01").header(CLAVE, e01)
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"pendientesDeEnvio\":40}"));
        jdbc.update("UPDATE sede SET ultimo_lote_en = now() - interval '20 minutes' WHERE codigo = 'E01'");

        mvc.perform(get("/api/v1/sedes/E01").header("Authorization", dueno()))
                .andExpect(jsonPath("$.alertas[0]").value("SINCRONIZACION_ATRASADA"));
    }
}
