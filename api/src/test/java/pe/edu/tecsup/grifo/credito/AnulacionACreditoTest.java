package pe.edu.tecsup.grifo.credito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import org.junit.jupiter.api.AfterEach;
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
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Anular con nota de crédito una venta a crédito (opción B, sin saldo a favor): baja lo pendiente de su
 * mes y el resto queda como devolución que el administrador registra.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AnulacionACreditoTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;
    @PersistenceContext
    private EntityManager em;

    private Escenario e;
    private String operador;
    private String admin;
    private int cliente;
    private int unidad;

    @BeforeEach
    void preparar() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        admin = Escenario.entrar(mvc, "v.admin");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"));
        cliente = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito) VALUES "
                + "('20601234565', 'Taxis de Prueba S.A.C.', 1000) RETURNING id", Integer.class);
        unidad = jdbc.queryForObject("INSERT INTO unidad_cliente (cliente_id, placa) VALUES (?, 'ABC123') RETURNING id",
                Integer.class, cliente);
    }

    @AfterEach
    void reiniciarPse() {
        pse.reiniciar();
    }

    private void sincronizar() {
        em.flush();
        em.clear();
    }

    /** Vende a crédito y devuelve el id de su factura. */
    private long vender(String importe) throws Exception {
        String venta = mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VentaJson.factura("20601234565", "Taxis de Prueba S.A.C.").importe(e.manguera, importe)
                                .pago("CREDITO", importe).aCreditoDe(cliente).unidad(unidad, 1000).json()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        sincronizar();
        return ((Number) JsonPath.read(venta, "$.comprobante.id")).longValue();
    }

    private void pagar(String monto) throws Exception {
        mvc.perform(post("/api/v1/clientes/" + cliente + "/pagos").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"monto\":" + monto + ",\"medio\":\"EFECTIVO\"}"))
                .andExpect(status().isCreated());
        sincronizar();
    }

    private void anular(long factura) throws Exception {
        mvc.perform(post("/api/v1/comprobantes/" + factura + "/nota-credito").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\":\"01\",\"descripcion\":\"Carga duplicada\"}"))
                .andExpect(status().isCreated());
        sincronizar();
    }

    /** Anula el último pago registrado (la transferencia rebotó). */
    private void anularUltimoPago() throws Exception {
        int pago = jdbc.queryForObject("SELECT max(id) FROM pago_cliente WHERE cliente_id = ?", Integer.class, cliente);
        mvc.perform(post("/api/v1/clientes/" + cliente + "/pagos/" + pago + "/anular")
                        .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\":\"La transferencia rebotó\"}"))
                .andExpect(status().isOk());
        sincronizar();
    }

    private BigDecimal porDevolver() {
        return jdbc.queryForObject("SELECT coalesce(sum(monto), 0) FROM devolucion_credito WHERE cliente_id = ? "
                + "AND estado = 'PENDIENTE'", BigDecimal.class, cliente);
    }

    private BigDecimal saldo() {
        return jdbc.queryForObject("SELECT saldo_pendiente FROM cliente WHERE id = ?", BigDecimal.class, cliente);
    }

    private long devoluciones() {
        return jdbc.queryForObject("SELECT count(*) FROM devolucion_credito WHERE cliente_id = ?", Long.class, cliente);
    }

    /**
     * Una venta a crédito de antes de V19: su mes no tiene movimientos, porque V19 dejó toda la deuda vieja
     * como saldo inicial del mes del despliegue (el actual en la prueba).
     */
    private long ventaDeAntesDeV19(String importe, String saldoInicial) throws Exception {
        long factura = vender(importe);
        long venta = jdbc.queryForObject("SELECT venta_id FROM comprobante WHERE id = ?", Long.class, factura);
        jdbc.update("DELETE FROM movimiento_credito WHERE venta_id = ?", venta);
        jdbc.update("UPDATE venta SET fecha_hora = fecha_hora - interval '1 month' WHERE id = ?", venta);
        jdbc.update("INSERT INTO movimiento_credito (cliente_id, periodo, tipo, monto, fecha) VALUES "
                + "(?, ?, 'SALDO_INICIAL', ?, now())", cliente, LibroCredito.periodoDe(Fechas.ahora()),
                new BigDecimal(saldoInicial));
        jdbc.update("UPDATE cliente SET saldo_pendiente = ? WHERE id = ?", new BigDecimal(saldoInicial), cliente);
        return factura;
    }

    @Test
    void anularVentaDeAntesDeV19BajaElSaldoInicial() throws Exception {
        long factura = ventaDeAntesDeV19("80.00", "300.00");
        anular(factura);
        assertThat(saldo()).isEqualByComparingTo("220.00");
        assertThat(devoluciones()).isZero();
        assertThat(jdbc.queryForObject("SELECT periodo FROM movimiento_credito WHERE cliente_id = ? AND tipo = 'ANULACION'",
                java.time.LocalDate.class, cliente)).isEqualTo(LibroCredito.periodoDe(Fechas.ahora()));
    }

    @Test
    void anularVentaDeAntesDeV19ConSaldoInicialPagadoEnParte() throws Exception {
        long factura = ventaDeAntesDeV19("80.00", "300.00");
        pagar("250.00");
        anular(factura);
        assertThat(saldo()).isEqualByComparingTo("0.00");
        assertThat(jdbc.queryForObject("SELECT monto FROM movimiento_credito WHERE cliente_id = ? AND tipo = 'ANULACION'",
                BigDecimal.class, cliente)).isEqualByComparingTo("50.00");
        assertThat(porDevolver()).isEqualByComparingTo("30.00");
    }

    @Test
    void devolucionDeUnaVentaDeAntesDeV19SeVeEnElMesDelSaldoInicialYSeCancelaConSuPago() throws Exception {
        long factura = ventaDeAntesDeV19("80.00", "300.00");
        pagar("250.00");
        anular(factura);
        String mes = LibroCredito.periodoDe(Fechas.ahora()).toString().substring(0, 7);
        mvc.perform(get("/api/v1/clientes/" + cliente + "/cuenta?mes=" + mes).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.devoluciones[0].monto").value(30.00));
        anularUltimoPago();
        assertThat(porDevolver()).isEqualByComparingTo("0.00");
        assertThat(saldo()).isEqualByComparingTo("220.00");
    }

    @Test
    void anularVentaDeUnPeriodoPendienteBajaLaDeuda() throws Exception {
        vender("60.00");
        long factura = vender("40.00");
        anular(factura);
        assertThat(saldo()).isEqualByComparingTo("60.00");
        assertThat(devoluciones()).isZero();
        assertThat(jdbc.queryForObject("SELECT monto FROM movimiento_credito WHERE cliente_id = ? AND tipo = 'ANULACION'",
                BigDecimal.class, cliente)).isEqualByComparingTo("40.00");
    }

    @Test
    void anularVentaDeUnPeriodoPagadoCreaDevolucion() throws Exception {
        long factura = vender("40.00");
        pagar("40.00");
        anular(factura);
        assertThat(saldo()).isEqualByComparingTo("0.00");
        assertThat(jdbc.queryForObject("SELECT monto FROM devolucion_credito WHERE cliente_id = ? AND estado = 'PENDIENTE'",
                BigDecimal.class, cliente)).isEqualByComparingTo("40.00");
    }

    @Test
    void anularConPeriodoParcialParteYParte() throws Exception {
        long factura = vender("40.00");
        pagar("30.00");
        anular(factura);
        assertThat(saldo()).isEqualByComparingTo("0.00");
        assertThat(jdbc.queryForObject("SELECT monto FROM movimiento_credito WHERE cliente_id = ? AND tipo = 'ANULACION'",
                BigDecimal.class, cliente)).isEqualByComparingTo("10.00");
        assertThat(jdbc.queryForObject("SELECT monto FROM devolucion_credito WHERE cliente_id = ?", BigDecimal.class,
                cliente)).isEqualByComparingTo("30.00");
    }

    @Test
    void registrarDevolucion() throws Exception {
        long factura = vender("40.00");
        pagar("40.00");
        anular(factura);
        int devolucion = jdbc.queryForObject("SELECT id FROM devolucion_credito WHERE cliente_id = ?", Integer.class, cliente);
        mvc.perform(post("/api/v1/clientes/" + cliente + "/devoluciones/" + devolucion + "/registrar")
                        .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"medio\":\"TRANSFERENCIA\",\"referencia\":\"DEV-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("REGISTRADA"));
        sincronizar();
        String mes = jdbc.queryForObject("SELECT to_char(periodo, 'YYYY-MM') FROM movimiento_credito WHERE cliente_id = ? "
                + "LIMIT 1", String.class, cliente);
        mvc.perform(get("/api/v1/clientes/" + cliente + "/cuenta?mes=" + mes).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.devoluciones[0].estado").value("REGISTRADA"))
                .andExpect(jsonPath("$.devoluciones[0].referencia").value("DEV-1"));
    }

    @Test
    void anularElPagoCancelaLaDevolucionQueSostenia() throws Exception {
        vender("100.00");
        long factura = vender("50.00");
        pagar("150.00");
        anular(factura);  // el mes estaba pagado: 50 por devolver
        anularUltimoPago();
        // Sin pago, la venta anulada vuelve a bajar la deuda: se deben solo los 100 consumidos.
        assertThat(saldo()).isEqualByComparingTo("100.00");
        assertThat(porDevolver()).isEqualByComparingTo("0.00");
        assertThat(jdbc.queryForObject("SELECT estado FROM devolucion_credito WHERE cliente_id = ?", String.class,
                cliente)).isEqualTo("CANCELADA");
        assertThat(jdbc.queryForObject("SELECT sum(monto) FROM movimiento_credito WHERE cliente_id = ? "
                + "AND tipo = 'ANULACION'", BigDecimal.class, cliente)).isEqualByComparingTo("50.00");
    }

    @Test
    void anularUnPagoMenorQueLaDevolucionSoloCancelaLoAnulado() throws Exception {
        vender("50.00");
        long factura = vender("100.00");
        pagar("140.00");
        pagar("10.00");
        anular(factura);  // 100 por devolver
        anularUltimoPago();  // rebota el de 10: de los 100, 10 ya no se pagaron
        assertThat(saldo()).isEqualByComparingTo("0.00");
        assertThat(porDevolver()).isEqualByComparingTo("90.00");
    }
}
