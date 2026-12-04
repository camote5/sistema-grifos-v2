package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

/**
 * Las ventas por mes y sede (docs/v2/backend.md 4.23): salen del consolidado, una fila por cada mes y sede del rango,
 * con ceros donde no hubo ventas.
 */
class VentasPorMesTest extends PruebaCentral {

    private String clave1;
    private int e01;
    private int e02;
    private String dueno;

    @BeforeEach
    void dosSedesConVentas() throws Exception {
        clave1 = sede("E01");
        String clave2 = sede("E02");
        e01 = jdbc.queryForObject("SELECT id FROM sede WHERE codigo = 'E01'", Integer.class);
        e02 = jdbc.queryForObject("SELECT id FROM sede WHERE codigo = 'E02'", Integer.class);
        dueno = dueno();
        // E01: dos ventas vigentes en noviembre (una a las 23:30 del 30/11 en Lima, que en UTC ya es diciembre), una en
        // galones y otra en m³, y una anulada que no cuenta. 5.00 + 5.01 = 10.01 → ticket 5.005 → 5.01 (HALF_UP).
        eventos("E01", clave1, "{\"tabla\":\"producto\",\"id\":1,\"datos\":{\"id\":1,\"codigo\":\"002\",\"nombre\":\"Regular\",\"unidad\":\"GAL\"}},"
                + "{\"tabla\":\"producto\",\"id\":2,\"datos\":{\"id\":2,\"codigo\":\"010\",\"nombre\":\"GNV\",\"unidad\":\"M3\"}},"
                + venta(1, "2026-11-30T23:30:00-05:00", "EMITIDA", "5.00", 1, "1.500") + ","
                + venta(2, "2026-11-10T10:00:00-05:00", "EMITIDA", "5.01", 2, "2.250") + ","
                + venta(3, "2026-11-15T10:00:00-05:00", "ANULADA", "999.00", 1, "100.000"));
        // E02: una sola venta, en setiembre.
        eventos("E02", clave2, "{\"tabla\":\"producto\",\"id\":1,\"datos\":{\"id\":1,\"codigo\":\"002\",\"nombre\":\"Regular\",\"unidad\":\"GAL\"}},"
                + venta(1, "2026-09-05T12:00:00-05:00", "EMITIDA", "30.00", 1, "3.000"));
    }

    private static String venta(int id, String fechaHora, String estado, String total, int producto, String cantidad) {
        return "{\"tabla\":\"venta\",\"id\":" + id + ",\"datos\":{\"id\":" + id + ",\"turno_caja_id\":1,\"fecha_hora\":\""
                + fechaHora + "\",\"estado\":\"" + estado + "\",\"total\":" + total + ",\"detalles\":[{\"producto_id\":"
                + producto + ",\"cantidad\":" + cantidad + ",\"importe\":" + total + "}],\"pagos\":[]}}";
    }

    private void eventos(String sede, String clave, String filas) throws Exception {
        mvc.perform(post("/api/v1/celdas/eventos").header(CELDA, sede).header(CLAVE, clave)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":1,\"lote\":1,\"filas\":[{\"tabla\":\"turno_caja\",\"id\":1,\"datos\":{\"id\":1}},"
                        + filas + "]}")).andExpect(status().isOk());
    }

    @Test
    void todasLasSedesConUnaFilaPorMesYSedeAunqueNoHayaVentas() throws Exception {
        String cuerpo = mvc.perform(get("/api/v1/reportes/meses").param("desde", "2026-09").param("hasta", "2026-12")
                .header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.desde").value("2026-09")).andExpect(jsonPath("$.hasta").value("2026-12"))
                .andExpect(jsonPath("$.sedes.length()").value(2))
                .andExpect(jsonPath("$.sedes[0].id").value(e01)).andExpect(jsonPath("$.sedes[0].codigo").value("E01"))
                .andExpect(jsonPath("$.sedes[0].nombre").value("Sede E01"))
                .andExpect(jsonPath("$.meses.length()").value(8))   // 4 meses × 2 sedes
                // ordenado por mes y luego por código de sede
                .andExpect(jsonPath("$.meses[0].mes").value("2026-09")).andExpect(jsonPath("$.meses[0].sedeCodigo").value("E01"))
                .andExpect(jsonPath("$.meses[0].ventas").value(0)).andExpect(jsonPath("$.meses[0].ticketPromedio").isEmpty())
                .andExpect(jsonPath("$.meses[0].volumenes.length()").value(0))
                .andExpect(jsonPath("$.meses[1].sedeId").value(e02)).andExpect(jsonPath("$.meses[1].ventas").value(1))
                .andExpect(jsonPath("$.meses[1].ticketPromedio").value(30.00))
                .andExpect(jsonPath("$.meses[2].mes").value("2026-10")).andExpect(jsonPath("$.meses[3].ventas").value(0))
                // noviembre en E01: la venta de las 23:30 del 30/11 (Lima) cuenta aquí; la anulada no
                .andExpect(jsonPath("$.meses[4].mes").value("2026-11")).andExpect(jsonPath("$.meses[4].sedeId").value(e01))
                .andExpect(jsonPath("$.meses[4].ventas").value(2)).andExpect(jsonPath("$.meses[4].total").value(10.01))
                .andExpect(jsonPath("$.meses[4].ticketPromedio").value(5.01))
                .andExpect(jsonPath("$.meses[4].volumenes.length()").value(2))
                .andExpect(jsonPath("$.meses[4].volumenes[0].unidad").value("GAL"))
                .andExpect(jsonPath("$.meses[4].volumenes[1].unidad").value("M3"))
                .andExpect(jsonPath("$.meses[6].mes").value("2026-12")).andExpect(jsonPath("$.meses[6].ventas").value(0))
                .andExpect(jsonPath("$.totalesPorSede.length()").value(2))
                .andExpect(jsonPath("$.totalesPorSede[0].sedeCodigo").value("E01"))
                .andExpect(jsonPath("$.totalesPorSede[0].ventas").value(2))
                .andExpect(jsonPath("$.totalesPorSede[1].sedeCodigo").value("E02"))
                .andExpect(jsonPath("$.totalesPorSede[1].total").value(30.00))
                .andReturn().getResponse().getContentAsString();
        // la escala exacta: dinero a 2 decimales, volúmenes a 3, ticket nulo sin ventas
        assertThat(cuerpo)
                .contains("{\"mes\":\"2026-09\",\"sedeId\":" + e01 + ",\"sedeCodigo\":\"E01\",\"ventas\":0,\"total\":0.00,"
                        + "\"ticketPromedio\":null,\"volumenes\":[]}")
                .contains("{\"mes\":\"2026-11\",\"sedeId\":" + e01 + ",\"sedeCodigo\":\"E01\",\"ventas\":2,\"total\":10.01,"
                        + "\"ticketPromedio\":5.01,\"volumenes\":[{\"unidad\":\"GAL\",\"cantidad\":1.500},"
                        + "{\"unidad\":\"M3\",\"cantidad\":2.250}]}")
                .contains("{\"sedeId\":" + e01 + ",\"sedeCodigo\":\"E01\",\"ventas\":2,\"total\":10.01,\"ticketPromedio\":5.01}")
                .contains("{\"sedeId\":" + e02 + ",\"sedeCodigo\":\"E02\",\"ventas\":1,\"total\":30.00,\"ticketPromedio\":30.00}");
    }

    @Test
    void unaSedeYElMesEsElDeLima() throws Exception {
        mvc.perform(get("/api/v1/reportes/meses").param("desde", "2026-09").param("hasta", "2026-11").param("sede", "E02")
                .header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.sedes.length()").value(1)).andExpect(jsonPath("$.sedes[0].codigo").value("E02"))
                .andExpect(jsonPath("$.meses.length()").value(3))
                .andExpect(jsonPath("$.meses[0].sedeCodigo").value("E02")).andExpect(jsonPath("$.meses[0].ventas").value(1))
                .andExpect(jsonPath("$.meses[2].ventas").value(0))
                .andExpect(jsonPath("$.totalesPorSede.length()").value(1));
        // solo noviembre: la venta de las 23:30 del 30/11 (04:30 del 1/12 en UTC) sigue entrando
        mvc.perform(get("/api/v1/reportes/meses").param("desde", "2026-11").param("hasta", "2026-11").param("sede", "E01")
                .header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.meses.length()").value(1)).andExpect(jsonPath("$.meses[0].ventas").value(2))
                .andExpect(jsonPath("$.meses[0].volumenes[0].cantidad").value(1.5));
        // solo diciembre: nada
        mvc.perform(get("/api/v1/reportes/meses").param("desde", "2026-12").param("hasta", "2026-12").param("sede", "E01")
                .header("Authorization", dueno)).andExpect(status().isOk())
                .andExpect(jsonPath("$.meses[0].ventas").value(0)).andExpect(jsonPath("$.totalesPorSede[0].ventas").value(0))
                .andExpect(jsonPath("$.totalesPorSede[0].ticketPromedio").isEmpty());
    }

    @Test
    void validaElRangoYLaSede() throws Exception {
        mvc.perform(get("/api/v1/reportes/meses").param("desde", "2026-09").header("Authorization", dueno))
                .andExpect(status().isBadRequest());
        for (String malo : new String[] {"2026-13", "2026-1", "2026-09-01", "+99999-01", "abc", "1999-12"}) {
            mvc.perform(get("/api/v1/reportes/meses").param("desde", malo).param("hasta", "2026-12")
                    .header("Authorization", dueno)).andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.title").value("Regla del negocio"));
        }
        mvc.perform(get("/api/v1/reportes/meses").param("desde", "2026-12").param("hasta", "9999-12")
                .header("Authorization", dueno)).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/v1/reportes/meses").param("desde", "2026-12").param("hasta", "2026-11")
                .header("Authorization", dueno)).andExpect(status().isUnprocessableContent());
        mvc.perform(get("/api/v1/reportes/meses").param("desde", "2025-01").param("hasta", "2026-12")
                .header("Authorization", dueno)).andExpect(status().isOk()).andExpect(jsonPath("$.meses.length()").value(48));
        mvc.perform(get("/api/v1/reportes/meses").param("desde", "2025-01").param("hasta", "2027-01")
                .header("Authorization", dueno)).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La comparación admite hasta 24 meses"));
        mvc.perform(get("/api/v1/reportes/meses").param("desde", "2026-09").param("hasta", "2026-12").param("sede", "X99")
                .header("Authorization", dueno)).andExpect(status().isNotFound());
    }

    @Test
    void esSoloDelDueno() throws Exception {
        mvc.perform(get("/api/v1/reportes/meses").param("desde", "2026-09").param("hasta", "2026-12"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/reportes/meses").param("desde", "2026-09").param("hasta", "2026-12")
                .header(CELDA, "E01").header(CLAVE, clave1)).andExpect(status().isForbidden());
    }
}
