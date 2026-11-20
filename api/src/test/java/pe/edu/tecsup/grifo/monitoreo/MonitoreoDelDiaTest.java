package pe.edu.tecsup.grifo.monitoreo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * El monitoreo del día no recorre la historia (docs/v2/backend.md 4.8): la consulta de "hoy" lee solo el
 * detalle de las ventas de hoy, por muchas que sean las de días anteriores.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class MonitoreoDelDiaTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private OffsetDateTime inicio;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        String operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":50}")).andExpect(status().is2xxSuccessful());
        for (int i = 0; i < 3; i++) {
            mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(VentaJson.boleta().galones(e.manguera, "2").pago("EFECTIVO", "33.00").json())).andExpect(status().is2xxSuccessful());
        }
        inicio = Fechas.ahora().minusHours(1);
        // 100 ventas de hace 5 días con 3 líneas cada una: 300 filas viejas de venta_detalle
        jdbc.update("""
                INSERT INTO venta (turno_caja_id, fecha_hora, subtotal, igv, total, uuid, terminal_id)
                SELECT (SELECT max(id) FROM turno_caja), now() - interval '5 days', 10, 0, 10, gen_random_uuid(), ?
                FROM generate_series(1, 100)""", e.terminal);
        jdbc.update("""
                INSERT INTO venta_detalle (venta_id, producto_id, cantidad, precio_unitario, importe)
                SELECT v.id, ?, 1, 1, 1 FROM venta v, generate_series(1, 3)
                WHERE v.fecha_hora < now() - interval '4 days'""", e.producto);
        jdbc.execute("ANALYZE venta_detalle");
        jdbc.execute("ANALYZE venta");
    }

    @Test
    void losTotalesDeHoySoloContaronLasVentasDeHoy() {
        Map<String, Object> fila = jdbc.queryForMap(MonitoreoService.SQL_HOY, inicio, e.estacion);
        assertThat(((Number) fila.get("ventas")).longValue()).isEqualTo(3);
        assertThat((BigDecimal) fila.get("total")).isEqualByComparingTo("99.00");
        assertThat((BigDecimal) fila.get("galones")).isEqualByComparingTo("6.000");
    }

    @Test
    void laConsultaDeHoyNoLeeElDetalleDeDiasAnteriores() throws Exception {
        String plan = jdbc.queryForObject("EXPLAIN (ANALYZE, FORMAT JSON) " + MonitoreoService.SQL_HOY,
                String.class, inicio, e.estacion);
        long filas = filasLeidas(new ObjectMapper().readTree(plan).get(0).get("Plan"), "venta_detalle");
        // mínimo 1: prueba que el nodo de venta_detalle existe en el plan y se leyó (no pasa en vacío)
        assertThat(filas).as("filas leídas de venta_detalle").isBetween(1L, 10L);
    }

    private static long filasLeidas(JsonNode nodo, String tabla) {
        long suma = 0;
        if (nodo.has("Relation Name") && tabla.equals(nodo.get("Relation Name").asText())) {
            suma += nodo.get("Actual Rows").asLong() * nodo.get("Actual Loops").asLong();
        }
        if (nodo.has("Plans")) {
            for (JsonNode hijo : nodo.get("Plans")) {
                suma += filasLeidas(hijo, tabla);
            }
        }
        return suma;
    }
}
