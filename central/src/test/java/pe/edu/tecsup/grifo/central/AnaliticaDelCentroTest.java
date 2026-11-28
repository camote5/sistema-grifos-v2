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

/**
 * Las vistas del esquema «analitica» del centro: las mismas que tiene cada sede, pero sobre el consolidado. La
 * analítica (Django) usa las MISMAS consultas en una sede y en el centro, así que aquí se prueban con ese SQL.
 */
class AnaliticaDelCentroTest extends PruebaCentral {

    /** El filtro de analitica/reportes/consultas.py: un rango de fechas y, si se pide, una estación. */
    private static final String VENTAS = "SELECT count(*) FILTER (WHERE v.estado = 'EMITIDA'),"
            + " COALESCE(sum(v.total) FILTER (WHERE v.estado = 'EMITIDA'), 0)"
            + " FROM analitica.venta v JOIN analitica.turno_caja c ON c.id = v.turno_caja_id"
            + " WHERE v.fecha_hora >= '2026-11-26'::timestamptz AND (?::smallint IS NULL OR c.estacion_id = ?)";

    private short e01;
    private short e02;

    @BeforeEach
    void dosSedesConLosMismosIds() throws Exception {
        String clave1 = sede("E01");
        String clave2 = sede("E02");
        e01 = jdbc.queryForObject("SELECT id FROM sede WHERE codigo = 'E01'", Short.class);
        e02 = jdbc.queryForObject("SELECT id FROM sede WHERE codigo = 'E02'", Short.class);
        // las dos sedes numeran igual: caja 1, venta 1, producto 1, manguera 1…
        enviar("E01", clave1, "165.00", "10.000");
        enviar("E02", clave2, "99.00", "6.000");
    }

    private void enviar(String sede, String clave, String total, String galones) throws Exception {
        String filas = "{\"tabla\":\"estacion\",\"id\":1,\"datos\":{\"id\":1,\"codigo\":\"" + sede + "\",\"nombre\":\"x\",\"activo\":true}},"
                + "{\"tabla\":\"producto\",\"id\":1,\"datos\":{\"id\":1,\"codigo\":\"002\",\"nombre\":\"Gasohol Regular\",\"unidad\":\"GAL\","
                + "\"combustible_clave\":\"GASOHOL_REGULAR\"}},"
                + "{\"tabla\":\"operador\",\"id\":1,\"datos\":{\"id\":1,\"username\":\"rosa\",\"nombre\":\"Rosa de " + sede + "\"}},"
                + "{\"tabla\":\"turno\",\"id\":1,\"datos\":{\"id\":1,\"nombre\":\"Mañana\"}},"
                + "{\"tabla\":\"terminal\",\"id\":1,\"datos\":{\"id\":1,\"codigo\":\"T1\"}},"
                + "{\"tabla\":\"isla\",\"id\":1,\"datos\":{\"id\":1,\"estacion_id\":1,\"codigo\":\"I1\"}},"
                + "{\"tabla\":\"surtidor\",\"id\":1,\"datos\":{\"id\":1,\"isla_id\":1,\"codigo\":\"S1\"}},"
                + "{\"tabla\":\"manguera\",\"id\":1,\"datos\":{\"id\":1,\"surtidor_id\":1,\"numero\":1}},"
                + "{\"tabla\":\"turno_caja\",\"id\":1,\"datos\":{\"id\":1,\"estacion_id\":1,\"operador_id\":1,\"turno_id\":1,"
                + "\"fecha\":\"2026-11-26\",\"estado\":\"ABIERTO\",\"abierto_en\":\"2026-11-26T06:00:00-05:00\"}},"
                + "{\"tabla\":\"venta\",\"id\":1,\"datos\":{\"id\":1,\"turno_caja_id\":1,\"terminal_id\":1,"
                + "\"fecha_hora\":\"2026-11-26T10:15:00-05:00\",\"estado\":\"EMITIDA\",\"subtotal\":1,\"igv\":1,\"total\":" + total + ","
                + "\"detalles\":[{\"venta_id\":1,\"producto_id\":1,\"despacho_id\":1,\"cantidad\":" + galones + ",\"importe\":" + total + "}],"
                + "\"pagos\":[{\"venta_id\":1,\"medio_pago\":\"EFECTIVO\",\"monto\":" + total + "}],"
                + "\"despachos\":[{\"id\":1,\"manguera_id\":1,\"tanque_id\":1,\"galones\":" + galones + ","
                + "\"fecha_hora\":\"2026-11-26T10:15:00-05:00\"}]}},"
                + "{\"tabla\":\"tanque\",\"id\":1,\"datos\":{\"id\":1,\"estacion_id\":1,\"codigo\":\"TQ1\",\"producto_id\":1,"
                + "\"capacidad_gal\":10000,\"activo\":true,\"stock_gal\":5000,\"porcentaje\":50,\"nivel\":\"NORMAL\"}}";
        mvc.perform(post("/api/v1/celdas/eventos").header(CELDA, sede).header(CLAVE, clave)
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":1,\"lote\":1,\"filas\":[" + filas + "]}"))
                .andExpect(status().isOk());
    }

    @Test
    void sinFiltroSeSumanLasVentasDeTodasLasSedesSinMezclarLasQueTienenElMismoId() {
        var fila = jdbc.queryForMap(VENTAS.replace("count(*) FILTER (WHERE v.estado = 'EMITIDA')", "count(*) AS n")
                .replace("COALESCE(sum(v.total) FILTER (WHERE v.estado = 'EMITIDA'), 0)", "sum(v.total) AS total"), new Object[] {null, null});
        assertThat(fila.get("n")).isEqualTo(2L);
        assertThat((BigDecimal) fila.get("total")).isEqualByComparingTo("264.00");
    }

    @Test
    void laEstacionDeLaAnaliticaDelCentroEsLaSede() {
        assertThat(jdbc.queryForList("SELECT codigo FROM analitica.estacion ORDER BY codigo", String.class))
                .containsExactly("E01", "E02");
        BigDecimal deLaE02 = jdbc.queryForObject("SELECT sum(v.total) FROM analitica.venta v"
                + " JOIN analitica.turno_caja c ON c.id = v.turno_caja_id WHERE c.estacion_id = ?::smallint", BigDecimal.class, e02);
        assertThat(deLaE02).isEqualByComparingTo("99.00");
        assertThat(jdbc.queryForObject("SELECT id FROM analitica.estacion WHERE codigo = 'E01'", Short.class)).isEqualTo(e01);
    }

    @Test
    void loDespachadoPorTanqueSeLeeConLaFormaDeUnaSedeYCadaDespachoEncuentraElTanqueDeSuSede() {
        var filas = jdbc.queryForList("SELECT e.codigo, t.codigo AS tanque, sum(d.galones) AS galones, min(d.fecha_hora) AS desde"
                + " FROM analitica.despacho_de_tanque d JOIN analitica.tanque t ON t.id = d.tanque_id"
                + " JOIN analitica.estacion e ON e.id = t.estacion_id GROUP BY e.codigo, t.codigo ORDER BY e.codigo");
        assertThat(filas).hasSize(2);   // el tanque 1 de cada sede es otro tanque: no se suman entre sí
        assertThat(filas.get(0).get("codigo")).isEqualTo("E01");
        assertThat((BigDecimal) filas.get(0).get("galones")).isEqualByComparingTo("10.000");
        assertThat((BigDecimal) filas.get(1).get("galones")).isEqualByComparingTo("6.000");
        assertThat(((java.sql.Timestamp) filas.get(0).get("desde")).toInstant())
                .isEqualTo(java.time.Instant.parse("2026-11-26T15:15:00Z"));
    }

    @Test
    void unDespachoQueLlegoSinTanqueNoApareceEnLoDespachadoPorTanque() {
        jdbc.update("UPDATE consolidado.despacho SET tanque_id = NULL, galones = NULL, fecha_hora = NULL WHERE sede_id = ?", e02);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM analitica.despacho_de_tanque", Integer.class)).isEqualTo(1);
    }

    @Test
    void elCombustibleSeAgrupaPorProductoEntreSedesYCadaDetalleEncuentraSuMangueraYSuOperador() {
        var combustible = jdbc.queryForMap("SELECT p.codigo, sum(d.cantidad) AS galones, count(*) AS lineas"
                + " FROM analitica.venta_detalle d JOIN analitica.venta v ON v.id = d.venta_id"
                + " JOIN analitica.producto p ON p.id = d.producto_id GROUP BY p.codigo");
        assertThat(combustible.get("codigo")).isEqualTo("002");
        assertThat((BigDecimal) combustible.get("galones")).isEqualByComparingTo("16.000");
        assertThat(combustible.get("lineas")).isEqualTo(2L);   // una por sede: los ids iguales no multiplican filas

        assertThat(jdbc.queryForList("SELECT e.codigo || ' ' || o.nombre FROM analitica.venta_detalle d"
                + " JOIN analitica.venta v ON v.id = d.venta_id JOIN analitica.turno_caja c ON c.id = v.turno_caja_id"
                + " JOIN analitica.operador o ON o.id = c.operador_id"
                + " JOIN analitica.despacho de ON de.id = d.despacho_id JOIN analitica.manguera m ON m.id = de.manguera_id"
                + " JOIN analitica.surtidor s ON s.id = m.surtidor_id JOIN analitica.isla i ON i.id = s.isla_id"
                + " JOIN analitica.estacion e ON e.id = i.estacion_id ORDER BY 1", String.class))
                .containsExactly("E01 Rosa de E01", "E02 Rosa de E02");
    }

    @Test
    void losPagosYElStockTambienVanPorSede() {
        assertThat(jdbc.queryForObject("SELECT sum(p.monto) FROM analitica.pago_venta p JOIN analitica.venta v"
                + " ON v.id = p.venta_id", BigDecimal.class)).isEqualByComparingTo("264.00");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM analitica.tanque t JOIN analitica.estacion e"
                + " ON e.id = t.estacion_id JOIN analitica.producto p ON p.id = t.producto_id", Integer.class)).isEqualTo(2);
    }

    @Test
    void laAnaliticaVeLaCuentaDelDuenoSinSuContrasena() {
        assertThat(jdbc.queryForObject("SELECT username || ' ' || activo FROM analitica.dueno", String.class))
                .isEqualTo("dueno true");
        assertThat(jdbc.queryForList("SELECT column_name::text FROM information_schema.columns"
                + " WHERE table_schema = 'analitica' AND table_name = 'dueno' ORDER BY 1", String.class))
                .containsExactly("activo", "id", "username");
    }

    @Test
    @org.springframework.transaction.annotation.Transactional
    void elRolDeLaAnaliticaLeeLasVistasYNingunaTabla() {
        // el rol lo crea el despliegue; aquí, lo mismo que hace él (la base de pruebas sí puede crear roles)
        jdbc.execute("DO $$ BEGIN IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname = 'grifo_analitica_centro') THEN"
                + " CREATE ROLE grifo_analitica_centro NOLOGIN; END IF; END $$");
        jdbc.execute("GRANT USAGE ON SCHEMA analitica TO grifo_analitica_centro");
        jdbc.execute("GRANT SELECT ON ALL TABLES IN SCHEMA analitica TO grifo_analitica_centro");
        jdbc.execute("SET LOCAL ROLE grifo_analitica_centro");

        assertThat(jdbc.queryForObject("SELECT count(*) FROM analitica.venta", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM analitica.estacion", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM analitica.despacho_de_tanque", Integer.class)).isEqualTo(2);
        for (String tabla : new String[] {"public.dueno", "public.sede", "public.orden", "consolidado.venta",
                "consolidado.despacho"}) {
            jdbc.execute("SAVEPOINT antes");
            org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.queryForObject("SELECT count(*) FROM " + tabla,
                    Integer.class)).as(tabla).rootCause().hasMessageContaining("permission denied");
            jdbc.execute("ROLLBACK TO SAVEPOINT antes");
        }
    }

    @Test
    void elDuenoRecibeElIdDeCadaSedeParaPedirSusReportes() throws Exception {
        mvc.perform(get("/api/v1/sedes").header("Authorization", dueno())).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value((int) e01)).andExpect(jsonPath("$[1].id").value((int) e02));
    }
}
