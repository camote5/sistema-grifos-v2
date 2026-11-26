package pe.edu.tecsup.grifo.reporte;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.IsoFields;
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
import pe.edu.tecsup.grifo.prueba.Playa;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Pruebas de los reportes (v2, docs/v2/backend.md 4.7). Una jornada: tres ventas (efectivo,
 * tarjeta y una factura), una anulada con nota de crédito y la caja cerrada con un faltante.
 * Criterios: el reporte suma solo lo vigente, separa por medio de pago, comprobante, producto,
 * manguera y operador, muestra la diferencia de caja y los comprobantes anulados; la semana y el
 * mes contienen el día; solo ADMIN, DUENO y REPORTES lo leen.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ReporteControllerTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;

    private Escenario e;
    private String dueno;
    /** Una cuenta tiene una sola sesión vigente (4.14): las pruebas usan la del escenario. */
    private String operador;

    @BeforeEach
    void unaJornada() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        String admin = Escenario.entrar(mvc, "v.admin");
        dueno = Escenario.entrar(mvc, "v.dueno");
        String caja = mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"))
                .andReturn().getResponse().getContentAsString();

        vender(operador, VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"));
        vender(operador, VentaJson.boleta().galones(e.manguera, "2").pago("TARJETA", "33.00"));
        vender(operador, VentaJson.factura("20131312955", "Transportes del Sur SAC").galones(e.manguera, "4")
                .pago("EFECTIVO", "66.00"));
        String anulada = vender(operador, VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50"));
        mvc.perform(post("/api/v1/comprobantes/" + JsonPath.read(anulada, "$.comprobante.id") + "/nota-credito")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"01\",\"descripcion\":\"Error de digitación\"}"));
        // Esperado: 100 + 165 + 66 = 331; contado 330 → faltan 1.00
        mvc.perform(post("/api/v1/cajas/" + JsonPath.read(caja, "$.id") + "/cierre")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"efectivoContado\":330.00}"));
    }

    @Test
    void elReporteDiarioSumaSoloLasVentasVigentes() throws Exception {
        mvc.perform(get("/api/v1/reportes/diario").param("estacionId", String.valueOf(e.estacion)).header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.periodo.tipo").value("DIARIO"))
                .andExpect(jsonPath("$.periodo.estacionCodigo").value(e.estacionCodigo))
                .andExpect(jsonPath("$.ventas.cantidad").value(3))
                .andExpect(jsonPath("$.ventas.anuladas").value(1))
                .andExpect(jsonPath("$.ventas.total").value(264.00))
                .andExpect(jsonPath("$.ventas.ticketPromedio").value(88.00))
                .andExpect(jsonPath("$.ventas.porMedioDePago.EFECTIVO").value(231.00))
                .andExpect(jsonPath("$.ventas.porMedioDePago.TARJETA").value(33.00))
                .andExpect(jsonPath("$.ventas.porComprobante.BOLETA").value(198.00))
                .andExpect(jsonPath("$.ventas.porComprobante.FACTURA").value(66.00))
                .andExpect(jsonPath("$.combustible.galones").value(16.000))
                .andExpect(jsonPath("$.combustible.porProducto[?(@.codigo == 'V-G90')].importe").value(264.00))
                .andExpect(jsonPath("$.combustible.porManguera[?(@.isla == 'V-I1')].galones").value(16.000));
    }

    @Test
    void muestraCadaOperadorConSusTerminalesYLaDiferenciaDeCaja() throws Exception {
        mvc.perform(get("/api/v1/reportes/diario").param("estacionId", String.valueOf(e.estacion))
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.operadores[?(@.operador == 'v.operador')].ventas").value(3))
                .andExpect(jsonPath("$.operadores[?(@.operador == 'v.operador')].nombre").value("Rosa Quispe"))
                .andExpect(jsonPath("$.comparacion.totalAnterior").value(0))
                .andExpect(jsonPath("$.comparacion.variacionTotal").isEmpty())
                .andExpect(jsonPath("$.operadores[?(@.operador == 'v.operador')].terminales[0]").value("V-T1"))
                .andExpect(jsonPath("$.cajas.cierres[?(@.operador == 'v.operador')].esperado").value(331.00))
                .andExpect(jsonPath("$.cajas.cierres[?(@.operador == 'v.operador')].diferencia").value(-1.00))
                .andExpect(jsonPath("$.inventario[?(@.tanque == 'V-TQ')].stockGal").value(-17.000))
                .andExpect(jsonPath("$.inventario[?(@.tanque == 'V-TQ')].nivel").value("CRITICO"))
                .andExpect(jsonPath("$.comprobantes.porEstado.ACEPTADO").value(3))
                .andExpect(jsonPath("$.comprobantes.porEstado.ANULADO").value(1))
                .andExpect(jsonPath("$.comprobantes.notasDeCredito").value(1))
                .andExpect(jsonPath("$.comprobantes.totalAnulado").value(16.50));
    }

    @Test
    void laSemanaYElMesIncluyenElDia() throws Exception {
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        String semana = hoy.get(IsoFields.WEEK_BASED_YEAR) + "-W"
                + String.format("%02d", hoy.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        mvc.perform(get("/api/v1/reportes/semanal").param("semana", semana).param("estacionId", String.valueOf(e.estacion))
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.periodo.clave").value(semana))
                .andExpect(jsonPath("$.ventas.total").value(264.00));
        mvc.perform(get("/api/v1/reportes/mensual").param("mes", YearMonth.now(Fechas.ZONA).toString())
                        .param("estacionId", String.valueOf(e.estacion)).header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.ventas.cantidad").value(3));
        mvc.perform(get("/api/v1/reportes/diario").param("fecha", hoy.minusDays(1).toString()).param("estacionId", String.valueOf(e.estacion))
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.ventas.cantidad").value(0))
                .andExpect(jsonPath("$.ventas.total").value(0))
                .andExpect(jsonPath("$.ventas.ticketPromedio").isEmpty());
    }

    @Test
    void unPeriodoMalEscritoDevuelve422() throws Exception {
        mvc.perform(get("/api/v1/reportes/semanal").param("semana", "43").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void losTotalesSeparanGalonesDeMetrosCubicos() throws Exception {
        int gnv = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad) "
                + "VALUES ('V-GNV', 'GNV', 'COMBUSTIBLE', 'M3') RETURNING id", Integer.class);
        jdbc.update("INSERT INTO precio_producto (producto_id, precio, vigente_desde, registrado_por) "
                + "VALUES (?, 2.00, now() - interval '1 day', ?)", gnv, e.admin);
        int tanque = jdbc.queryForObject("INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, "
                + "nivel_minimo_gal, nivel_critico_gal) VALUES (?, 'V-TQ-GNV', ?, 3000, 600, 200) RETURNING id",
                Integer.class, e.estacion, gnv);
        int manguera = Playa.manguera(jdbc, jdbc.queryForObject("SELECT surtidor_id FROM manguera WHERE id = ?",
                Integer.class, e.manguera), tanque);
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":0}"));
        vender(operador, VentaJson.boleta().galones(manguera, "5").pago("EFECTIVO", "10.00"));

        mvc.perform(get("/api/v1/reportes/diario").param("estacionId", String.valueOf(e.estacion))
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.combustible.volumenes.length()").value(2))
                .andExpect(jsonPath("$.combustible.volumenes[0].unidad").value("GAL"))
                .andExpect(jsonPath("$.combustible.volumenes[0].cantidad").value(16.000))
                .andExpect(jsonPath("$.combustible.volumenes[1].unidad").value("M3"))
                .andExpect(jsonPath("$.combustible.volumenes[1].cantidad").value(5.000))
                .andExpect(jsonPath("$.combustible.porProducto[?(@.codigo == 'V-GNV')].unidad").value("M3"))
                .andExpect(jsonPath("$.combustible.porManguera[?(@.mangueraId == " + manguera + ")].unidad").value("M3"))
                .andExpect(jsonPath("$.operadores[?(@.operador == 'v.operador')].volumenes.length()").value(2));
    }

    @Test
    void elOperadorNoLeeReportes() throws Exception {
        mvc.perform(get("/api/v1/reportes/diario").header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }

    private String vender(String token, VentaJson venta) throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(venta.json()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }
}
