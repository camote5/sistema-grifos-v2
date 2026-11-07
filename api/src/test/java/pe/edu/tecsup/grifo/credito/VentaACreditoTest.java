package pe.edu.tecsup.grifo.credito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * La venta con una empresa con línea de crédito (capas 1 a 3): a crédito, siempre factura, un solo pago
 * por el total, placa del padrón, kilometraje, línea activa, combustible permitido y topes. Al contado es
 * una venta normal: sin placa ni kilometraje, sin importar la línea ni la deuda.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class VentaACreditoTest {

    static final String RUC = "20601234565";
    static final String RAZON = "Taxis de Prueba S.A.C.";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;

    private Escenario e;
    private String operador;
    private int cliente;
    private int unidad;

    @BeforeEach
    void preparar() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"));
        cliente = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito) VALUES (?, ?, 1000) "
                + "RETURNING id", Integer.class, RUC, RAZON);
        unidad = jdbc.queryForObject("INSERT INTO unidad_cliente (cliente_id, placa, tope_por_carga, tope_por_dia) "
                + "VALUES (?, 'ABC123', 100, 150) RETURNING id", Integer.class, cliente);
    }

    @AfterEach
    void reiniciarPse() {
        pse.reiniciar();
    }

    private ResultActions vender(VentaJson venta) throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content(venta.json()));
    }

    private VentaJson facturaACredito(String importe) {
        return VentaJson.factura(RUC, RAZON).importe(e.manguera, importe).pago("CREDITO", importe).aCreditoDe(cliente);
    }

    @Test
    void ventaACreditoGuardaPlacaYKilometraje() throws Exception {
        vender(facturaACredito("33.00").unidad(unidad, 120500))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.placa").value("ABC123"))
                .andExpect(jsonPath("$.kilometraje").value(120500));
        assertThat(jdbc.queryForObject("SELECT monto FROM movimiento_credito WHERE cliente_id = ? AND tipo = 'CONSUMO'",
                BigDecimal.class, cliente)).isEqualByComparingTo("33.00");
        assertThat(jdbc.queryForObject("SELECT extract(day FROM periodo) FROM movimiento_credito WHERE cliente_id = ?",
                Integer.class, cliente)).isEqualTo(1);
    }

    @Test
    void boletaACreditoSeRechaza() throws Exception {
        vender(VentaJson.boleta().importe(e.manguera, "33.00").pago("CREDITO", "33.00").aCreditoDe(cliente)
                .unidad(unidad, 1000))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Una venta a crédito se emite con factura"));
    }

    @Test
    void lineaSuspendidaNoVende() throws Exception {
        jdbc.update("UPDATE cliente SET estado_linea = 'SUSPENDIDA', estado_motivo = 'Falta de pago del período "
                + "10/2026' WHERE id = ?", cliente);
        vender(facturaACredito("33.00").unidad(unidad, 1000))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La línea de crédito de " + RAZON
                        + " está suspendida: Falta de pago del período 10/2026"));
    }

    @Test
    void placaDeOtraEmpresaNoVende() throws Exception {
        int otra = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito) VALUES "
                + "('20607654329', 'Otra S.A.C.', 1000) RETURNING id", Integer.class);
        int ajena = jdbc.queryForObject("INSERT INTO unidad_cliente (cliente_id, placa) VALUES (?, 'XYZ999') "
                + "RETURNING id", Integer.class, otra);
        vender(facturaACredito("33.00").unidad(ajena, 1000))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La placa no está autorizada para el crédito de " + RAZON));
    }

    @Test
    void sinPlacaNiKilometrajeNoVende() throws Exception {
        vender(facturaACredito("33.00"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Elige la placa de la unidad de " + RAZON));
        vender(facturaACredito("33.00").unidad(unidad, -1))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Indica el kilometraje"));
    }

    @Test
    void combustibleNoPermitidoNoVende() throws Exception {
        int otro = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad) VALUES ('V-GNV', 'GNV', "
                + "'COMBUSTIBLE', 'M3') RETURNING id", Integer.class);
        jdbc.update("INSERT INTO unidad_cliente_producto (unidad_id, producto_id) VALUES (?, ?)", unidad, otro);
        vender(facturaACredito("33.00").unidad(unidad, 1000))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La placa ABC123 no puede cargar Gasohol 90"));
    }

    @Test
    void superaElTopePorCarga() throws Exception {
        vender(facturaACredito("120.00").unidad(unidad, 1000))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El tope por carga de ABC123 es S/ 100.00"));
    }

    @Test
    void superaElTopeDelDia() throws Exception {
        vender(facturaACredito("80.00").unidad(unidad, 1000)).andExpect(status().isCreated());
        vender(facturaACredito("80.00").unidad(unidad, 1010))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("A ABC123 le quedan S/ 70.00 de su tope del día"));
    }

    @Test
    void alContadoUnaEmpresaConLineaVendeSinPlaca() throws Exception {
        jdbc.update("UPDATE cliente SET estado_linea = 'DESHABILITADA', estado_motivo = 'Contrato terminado', "
                + "saldo_pendiente = 900 WHERE id = ?", cliente);
        jdbc.update("UPDATE unidad_cliente SET activa = false WHERE cliente_id = ?", cliente);
        vender(VentaJson.factura(RUC, RAZON).importe(e.manguera, "50.00").pago("EFECTIVO", "50.00"))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT saldo_pendiente FROM cliente WHERE id = ?", BigDecimal.class, cliente))
                .isEqualByComparingTo("900.00");
    }

    @Test
    void alContadoNoSeIndicaPlaca() throws Exception {
        vender(VentaJson.factura(RUC, RAZON).importe(e.manguera, "50.00").pago("EFECTIVO", "50.00")
                .unidad(unidad, 2000))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La placa y el kilometraje solo van con una venta a crédito"));
    }

    @Test
    void creditoMezcladoConOtroMedioSeRechaza() throws Exception {
        vender(VentaJson.factura(RUC, RAZON).importe(e.manguera, "50.00").pago("CREDITO", "30.00")
                .pago("EFECTIVO", "20.00").aCreditoDe(cliente).unidad(unidad, 1000))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Una venta a crédito se paga entera a crédito"));
        vender(facturaACredito("50.00").pago("EFECTIVO", "0.00").unidad(unidad, 1000))
                .andExpect(status().is4xxClientError());
        assertThat(jdbc.queryForObject("SELECT saldo_pendiente FROM cliente WHERE id = ?", BigDecimal.class, cliente))
                .isEqualByComparingTo("0.00");
    }

    @Test
    void lineaSuspendidaSinMotivoNoDiceNull() throws Exception {
        jdbc.update("UPDATE cliente SET estado_linea = 'SUSPENDIDA', estado_motivo = NULL WHERE id = ?", cliente);
        vender(facturaACredito("33.00").unidad(unidad, 1000))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La línea de crédito de " + RAZON + " está suspendida"));
    }

    @Test
    void sinEmpresaConLineaNoSeIndicaPlaca() throws Exception {
        vender(VentaJson.boleta().importe(e.manguera, "20.00").pago("EFECTIVO", "20.00").unidad(unidad, 10))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail")
                        .value("La placa y el kilometraje solo van con una venta a crédito"));
    }

    @Test
    void consultaDeDocumentoNoMuestraDisponibleNegativo() throws Exception {
        jdbc.update("UPDATE cliente SET saldo_pendiente = 1200 WHERE id = ?", cliente);
        mvc.perform(get("/api/v1/clientes/documento/" + RUC).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.creditoDisponible").value(0.0));
    }

    @Test
    void consultaDeDocumentoTraeEstadoYPlacas() throws Exception {
        mvc.perform(get("/api/v1/clientes/documento/" + RUC).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.clienteCreditoId").value(cliente))
                .andExpect(jsonPath("$.lineaEstado").value("ACTIVA"))
                .andExpect(jsonPath("$.unidades[0].placa").value("ABC123"));
    }
}
