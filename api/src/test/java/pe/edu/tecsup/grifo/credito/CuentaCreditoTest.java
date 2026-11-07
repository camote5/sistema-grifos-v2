package pe.edu.tecsup.grifo.credito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/** Estado de cuenta por mes, pagos (al período más antiguo, sin saldo a favor) y adjuntos. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class CuentaCreditoTest {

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
    private String admin;
    private int cliente;
    private LocalDate esteMes;
    private LocalDate mesPasado;

    @BeforeEach
    void preparar() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
        cliente = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito) VALUES "
                + "('20601234565', 'Taxis de Prueba S.A.C.', 1000) RETURNING id", Integer.class);
        esteMes = LibroCredito.periodoDe(Fechas.ahora());
        mesPasado = esteMes.minusMonths(1);
    }

    @AfterEach
    void reiniciarPse() {
        pse.reiniciar();
    }

    /**
     * La prueba y las peticiones comparten la transacción: se envía y se olvida lo de JPA antes de leer o
     * escribir con JDBC, como si cada petición fuera aparte.
     */
    private void sincronizar() {
        em.flush();
        em.clear();
    }

    /** Un consumo en el libro y en la deuda, sin pasar por una venta. */
    private void consumo(LocalDate periodo, String monto) {
        sincronizar();
        jdbc.update("INSERT INTO movimiento_credito (cliente_id, periodo, tipo, monto, fecha) VALUES (?, ?, 'CONSUMO', ?, now())",
                cliente, periodo, new BigDecimal(monto));
        jdbc.update("UPDATE cliente SET saldo_pendiente = saldo_pendiente + ? WHERE id = ?", new BigDecimal(monto), cliente);
    }

    private ResultActions pagar(String monto) throws Exception {
        ResultActions r = mvc.perform(post("/api/v1/clientes/" + cliente + "/pagos").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"monto\":" + monto + ",\"medio\":\"TRANSFERENCIA\",\"referencia\":\"OP-1\"}"));
        sincronizar();
        return r;
    }

    private ResultActions periodos() throws Exception {
        return mvc.perform(get("/api/v1/clientes/" + cliente + "/periodos").header("Authorization", "Bearer " + admin));
    }

    private void suspendidaPorElSistema() {
        jdbc.update("UPDATE cliente SET estado_linea = 'SUSPENDIDA', estado_motivo = 'Falta de pago', "
                + "estado_por_sistema = true WHERE id = ?", cliente);
    }

    private String estadoLinea() {
        sincronizar();
        return jdbc.queryForObject("SELECT estado_linea FROM cliente WHERE id = ?", String.class, cliente);
    }

    @Test
    void pagoAplicaAlPeriodoMasAntiguo() throws Exception {
        consumo(mesPasado, "300.00");
        consumo(esteMes, "200.00");
        pagar("350.00").andExpect(status().isCreated())
                .andExpect(jsonPath("$.aplicado.length()").value(2));
        periodos().andExpect(jsonPath("$[0].estado").value("PAGADO"))
                .andExpect(jsonPath("$[1].estado").value("PARCIAL"))
                .andExpect(jsonPath("$[1].pendiente").value(150.00));
        sincronizar();
        assertThat(jdbc.queryForObject("SELECT saldo_pendiente FROM cliente WHERE id = ?", BigDecimal.class, cliente))
                .isEqualByComparingTo("150.00");
    }

    @Test
    void pagoExactoCubreDosPeriodos() throws Exception {
        consumo(mesPasado, "1234.56");
        consumo(esteMes, "0.44");
        jdbc.update("UPDATE cliente SET limite_credito = 5000 WHERE id = ?", cliente);
        pagar("1235.00").andExpect(status().isCreated());
        periodos().andExpect(jsonPath("$[0].estado").value("PAGADO")).andExpect(jsonPath("$[0].pendiente").value(0))
                .andExpect(jsonPath("$[1].estado").value("PAGADO")).andExpect(jsonPath("$[1].pendiente").value(0));
    }

    @Test
    void pagoRepartidoMuestraLoAplicadoEnCadaMes() throws Exception {
        consumo(mesPasado, "300.00");
        consumo(esteMes, "200.00");
        pagar("500.00").andExpect(status().isCreated());
        mvc.perform(get("/api/v1/clientes/" + cliente + "/cuenta?mes=" + mesPasado.toString().substring(0, 7))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagos[0].monto").value(500.00))
                .andExpect(jsonPath("$.pagos[0].aplicadoAlMes").value(300.00));
        mvc.perform(get("/api/v1/clientes/" + cliente + "/cuenta?mes=" + esteMes.toString().substring(0, 7))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pagos[0].aplicadoAlMes").value(200.00));
    }

    private ResultActions pagarConUuid(String monto, String uuid) throws Exception {
        ResultActions r = mvc.perform(post("/api/v1/clientes/" + cliente + "/pagos").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"monto\":" + monto + ",\"medio\":\"EFECTIVO\",\"uuid\":\"" + uuid + "\"}"));
        sincronizar();
        return r;
    }

    @Test
    void pagoRepetidoConElMismoUuidSeRegistraUnaVez() throws Exception {
        consumo(esteMes, "300.00");
        String uuid = "7d3f6a1e-2b4c-4e8f-9a1b-3c5d7e9f1a2b";
        String primero = pagarConUuid("100.00", uuid).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String segundo = pagarConUuid("100.00", uuid).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat((Integer) JsonPath.read(segundo, "$.id")).isEqualTo(JsonPath.read(primero, "$.id"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pago_cliente WHERE cliente_id = ?", Long.class, cliente))
                .isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT saldo_pendiente FROM cliente WHERE id = ?", BigDecimal.class, cliente))
                .isEqualByComparingTo("200.00");
    }

    @Test
    void pagoSinUuidSigueFuncionando() throws Exception {
        consumo(esteMes, "300.00");
        pagar("100.00").andExpect(status().isCreated());
        pagar("100.00").andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM pago_cliente WHERE cliente_id = ?", Long.class, cliente))
                .isEqualTo(2L);
    }

    @Test
    void pagoMayorQueLaDeudaSeRechaza() throws Exception {
        consumo(esteMes, "100.00");
        pagar("100.01").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El pago supera la deuda (S/ 100.00)"));
    }

    @Test
    void pagoCompletoReactivaLaLineaSuspendidaPorElSistema() throws Exception {
        consumo(mesPasado, "300.00");
        suspendidaPorElSistema();
        pagar("300.00").andExpect(status().isCreated());
        assertThat(estadoLinea()).isEqualTo("ACTIVA");
        assertThat(jdbc.queryForObject("SELECT motivo FROM historial_linea_credito WHERE cliente_id = ?", String.class,
                cliente)).isEqualTo("Reactivada por pago");
    }

    @Test
    void pagoNoReactivaLaSuspendidaPorElAdministrador() throws Exception {
        consumo(mesPasado, "300.00");
        jdbc.update("UPDATE cliente SET estado_linea = 'SUSPENDIDA', estado_motivo = 'Revisión', estado_por_sistema = false "
                + "WHERE id = ?", cliente);
        pagar("300.00").andExpect(status().isCreated());
        assertThat(estadoLinea()).isEqualTo("SUSPENDIDA");
    }

    @Test
    void pagoParcialNoReactiva() throws Exception {
        consumo(mesPasado, "300.00");
        suspendidaPorElSistema();
        pagar("100.00").andExpect(status().isCreated());
        assertThat(estadoLinea()).isEqualTo("SUSPENDIDA");
    }

    @Test
    void anularPagoSubeLaDeudaYVuelveASuspender() throws Exception {
        consumo(mesPasado, "300.00");
        suspendidaPorElSistema();
        String pago = pagar("300.00").andReturn().getResponse().getContentAsString();
        int id = JsonPath.read(pago, "$.id");
        consumo(esteMes, "1000.00");  // vuelve a consumir todo el límite
        mvc.perform(post("/api/v1/clientes/" + cliente + "/pagos/" + id + "/anular")
                        .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"motivo\":\"La transferencia rebotó\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.anulado").value(true));
        sincronizar();
        assertThat(jdbc.queryForObject("SELECT saldo_pendiente FROM cliente WHERE id = ?", BigDecimal.class, cliente))
                .isEqualByComparingTo("1300.00");
        assertThat(estadoLinea()).isEqualTo("SUSPENDIDA");
        mvc.perform(get("/api/v1/clientes/" + cliente + "/cuenta?mes=" + esteMes.toString().substring(0, 7))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.disponible").value(0));
    }

    @Test
    void ventaDeLaUltimaNocheEsDeEseMes() {
        assertThat(LibroCredito.periodoDe(OffsetDateTime.parse("2026-11-30T23:59:00-05:00")))
                .isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(LibroCredito.periodoDe(OffsetDateTime.parse("2026-12-01T00:00:00-05:00")))
                .isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(LibroCredito.periodoDe(OffsetDateTime.parse("2026-12-01T04:30:00Z")))
                .isEqualTo(LocalDate.of(2026, 11, 1));
    }

    private int pagoCualquiera() throws Exception {
        consumo(esteMes, "100.00");
        return JsonPath.read(pagar("50.00").andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResultActions adjuntar(int pago, MockMultipartFile archivo) throws Exception {
        return mvc.perform(multipart("/api/v1/clientes/" + cliente + "/pagos/" + pago + "/documentos").file(archivo)
                .header("Authorization", "Bearer " + admin));
    }

    @Test
    void adjuntoPdfSeGuardaYSeDescarga() throws Exception {
        int pago = pagoCualquiera();
        byte[] pdf = "%PDF-1.4 contrato firmado".getBytes();
        String creado = adjuntar(pago, new MockMultipartFile("archivo", "contrato.pdf", "application/pdf", pdf))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipoContenido").value("application/pdf"))
                .andReturn().getResponse().getContentAsString();
        int doc = JsonPath.read(creado, "$.id");
        byte[] bajado = mvc.perform(get("/api/v1/clientes/" + cliente + "/documentos/" + doc)
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"contrato.pdf\""))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(bajado).isEqualTo(pdf);
    }

    @Test
    void documentoConNombreFueraDeLatin1SeDescargaConSuNombre() throws Exception {
        int pago = pagoCualquiera();
        String creado = adjuntar(pago, new MockMultipartFile("archivo", "constancia\u2013pago.pdf", "application/pdf",
                "%PDF-1.4 constancia".getBytes())).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        int doc = JsonPath.read(creado, "$.id");
        String cabecera = mvc.perform(get("/api/v1/clientes/" + cliente + "/documentos/" + doc)
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader("Content-Disposition");
        assertThat(cabecera).contains("filename*=UTF-8''constancia%E2%80%93pago.pdf");
    }

    @Test
    void adjuntoQueNoEsPdfSeRechaza() throws Exception {
        int pago = pagoCualquiera();
        adjuntar(pago, new MockMultipartFile("archivo", "contrato.pdf", "application/pdf", "MZ\u0090\u0000".getBytes()))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Solo se adjuntan PDF, JPG o PNG de hasta 5 MB"));
    }

    @Test
    void adjuntoDeMasDe5MbSeRechaza() throws Exception {
        int pago = pagoCualquiera();
        byte[] grande = new byte[5 * 1024 * 1024 + 1];
        System.arraycopy("%PDF".getBytes(), 0, grande, 0, 4);
        adjuntar(pago, new MockMultipartFile("archivo", "grande.pdf", "application/pdf", grande))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void operadorNoVePagos() throws Exception {
        String operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(get("/api/v1/clientes/" + cliente + "/periodos").header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/clientes/" + cliente + "/cuenta").header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }

    @Test
    void estadoDeCuentaListaLosComprobantesDelMes() throws Exception {
        String operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"));
        int unidad = jdbc.queryForObject("INSERT INTO unidad_cliente (cliente_id, placa) VALUES (?, 'ABC123') "
                + "RETURNING id", Integer.class, cliente);
        for (String importe : new String[] {"33.00", "16.50"}) {
            mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(VentaJson.factura("20601234565", "Taxis de Prueba S.A.C.").importe(e.manguera, importe)
                            .pago("CREDITO", importe).aCreditoDe(cliente).unidad(unidad, 5000).json()))
                    .andExpect(status().isCreated());
        }
        mvc.perform(get("/api/v1/clientes/" + cliente + "/cuenta?mes=" + esteMes.toString().substring(0, 7))
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cargos.length()").value(2))
                .andExpect(jsonPath("$.cargos[0].comprobante").value(org.hamcrest.Matchers.startsWith(e.serieFactura)))
                .andExpect(jsonPath("$.cargos[0].placa").value("ABC123"))
                .andExpect(jsonPath("$.cargos[0].kilometraje").value(5000))
                .andExpect(jsonPath("$.cargado").value(49.50))
                .andExpect(jsonPath("$.estado").value("PENDIENTE"));
    }
}
