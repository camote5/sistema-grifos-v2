package pe.edu.tecsup.grifo.facturacion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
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
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Pruebas de los comprobantes (v2, docs/v2/backend.md 4.4 y 4.5). Criterios:
 * 1. Anular solo con nota de crédito, solo el administrador, solo si el comprobante fue aceptado
 *    y una sola vez. La nota usa la serie de la misma letra (BC01 para boletas).
 * 2. Al aceptarse la nota, el comprobante original queda ANULADO y la venta ANULADA; si fue a
 *    crédito, el monto vuelve a la línea del cliente.
 * 3. Un comprobante que no se pudo enviar queda en cola; al reintentar se envía una sola vez.
 * 4. Sin datos de la empresa no se emite: queda en cola con el motivo.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ComprobanteControllerTest {

    private static final String BASE = "/api/v1/comprobantes";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;
    @Autowired
    private EmisorComprobantes emisor;
    @PersistenceContext
    private EntityManager em;

    private Escenario e;
    private String operador;
    private String admin;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        admin = Escenario.entrar(mvc, "v.admin");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"));
    }

    @BeforeEach
    @AfterEach
    void reiniciarPse() {
        pse.reiniciar();
    }

    // ---------- 1 y 2. nota de crédito ----------

    @Test
    void laNotaDeCreditoAnulaElComprobanteYLaVenta() throws Exception {
        String venta = vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"));
        long boleta = ((Number) JsonPath.read(venta, "$.comprobante.id")).longValue();
        long ventaId = ((Number) JsonPath.read(venta, "$.id")).longValue();

        anular(admin, boleta, "01")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tipoDescripcion").value("NOTA_CREDITO"))
                .andExpect(jsonPath("$.serie").value(e.serieNotaBoleta))
                .andExpect(jsonPath("$.estado").value("ACEPTADO"))
                .andExpect(jsonPath("$.total").value(165.00))
                .andExpect(jsonPath("$.referenciaId").value(boleta))
                .andExpect(jsonPath("$.motivoCodigo").value("01"));

        mvc.perform(get(BASE + "/" + boleta).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.estado").value("ANULADO"));
        mvc.perform(get("/api/v1/ventas/" + ventaId).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.estado").value("ANULADA"))
                .andExpect(jsonPath("$.motivoAnulacion").value("Cliente desistió"));
        anular(admin, boleta, "01").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.endsWith("está ANULADO")));
    }

    @Test
    void mientrasLaNotaEstaEnColaNoSePuedeEmitirOtra() throws Exception {
        long boleta = comprobanteDe(vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50")));
        pse.cambiarModo(PseSimulado.Modo.SIN_CONEXION);
        anular(admin, boleta, "01").andExpect(status().isCreated()).andExpect(jsonPath("$.estado").value("ENVIADO"));

        mvc.perform(get(BASE + "/" + boleta).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.estado").value("ACEPTADO"));
        anular(admin, boleta, "01").andExpect(status().isConflict());
    }

    @Test
    void soloElAdministradorAnulaYSoloComprobantesAceptados() throws Exception {
        long boleta = comprobanteDe(vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50")));
        anular(operador, boleta, "01").andExpect(status().isForbidden());
        anular(admin, boleta, "02").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El motivo 02 (error en el RUC) solo aplica a facturas"));

        pse.cambiarModo(PseSimulado.Modo.SIN_CONEXION);
        long pendiente = comprobanteDe(vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50")));
        anular(admin, pendiente, "01").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.endsWith("está ENVIADO")));
    }

    @Test
    void anularUnaVentaACreditoDevuelveElDisponibleAlCliente() throws Exception {
        int cliente = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito) "
                + "VALUES ('20600000005', 'Transportes del Norte SAC', 500) RETURNING id", Integer.class);
        int unidad = jdbc.queryForObject("INSERT INTO unidad_cliente (cliente_id, placa) VALUES (?, 'TDN001') "
                + "RETURNING id", Integer.class, cliente);
        String venta = vender(VentaJson.factura("20600000005", "x").galones(e.manguera, "10").pago("CREDITO", "165.00")
                .aCreditoDe(cliente).unidad(unidad, 1000));
        // La razón social del comprobante es la de SUNAT (aquí, la del proveedor simulado), no la registrada.
        assertThat(((String) JsonPath.read(venta, "$.comprobante.clienteNombre")))
                .isEqualTo("EMPRESA DE PRUEBA 20600000005 S.A.C.");
        mvc.perform(get("/api/v1/clientes/" + cliente).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.saldoPendiente").value(165.00))
                .andExpect(jsonPath("$.disponible").value(335.00));

        anular(admin, comprobanteDe(venta), "02").andExpect(status().isCreated())
                .andExpect(jsonPath("$.serie").value(e.serieNotaFactura));
        mvc.perform(get("/api/v1/clientes/" + cliente).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.saldoPendiente").value(0.00))
                .andExpect(jsonPath("$.disponible").value(500.00));
    }

    // ---------- 3 y 4. cola y reintentos ----------

    @Test
    void unComprobanteEnColaSeEnviaUnaSolaVezAlReintentar() throws Exception {
        pse.cambiarModo(PseSimulado.Modo.SIN_CONEXION);
        String venta = vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50"));
        long id = comprobanteDe(venta);
        int numero = JsonPath.read(venta, "$.comprobante.numero");

        // Antes de la espera, la cola no lo vuelve a tomar.
        emisor.intentar(id);
        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.intentos").value(1));

        pse.cambiarModo(PseSimulado.Modo.ACEPTAR);
        mvc.perform(post(BASE + "/" + id + "/reintentar").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("ACEPTADO"))
                .andExpect(jsonPath("$.intentos").value(2))
                .andExpect(jsonPath("$.hash").isNotEmpty());
        assertThat(pse.enviosDe("03", e.serieBoleta, numero)).isEqualTo(1);

        mvc.perform(post(BASE + "/" + id + "/reintentar").header("Authorization", "Bearer " + admin))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void laColaRecogeLosPendientesCuandoLesToca() throws Exception {
        pse.cambiarModo(PseSimulado.Modo.SIN_CONEXION);
        long id = comprobanteDe(vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50")));
        pse.cambiarModo(PseSimulado.Modo.ACEPTAR);
        em.flush();
        jdbc.update("UPDATE comprobante SET proximo_intento = now() - interval '1 second' WHERE id = ?", id);
        em.clear();

        assertThat(emisor.procesarCola()).isGreaterThanOrEqualTo(1);
        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.estado").value("ACEPTADO"));
    }

    @Test
    void sinDatosDeLaEmpresaElComprobanteEsperaEnCola() throws Exception {
        jdbc.update("DELETE FROM empresa");
        String venta = vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50"));
        assertThat((String) JsonPath.read(venta, "$.comprobante.estado")).isEqualTo("ENVIADO");
        assertThat((String) JsonPath.read(venta, "$.comprobante.mensajeRespuesta"))
                .startsWith("Faltan los datos de la empresa emisora");
    }

    @Test
    void elOperadorSoloVeLosComprobantesDeSusVentas() throws Exception {
        long id = comprobanteDe(vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50")));
        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + operador)).andExpect(status().isOk());
        String otro = Escenario.entrar(mvc, "v.operador2");
        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + otro)).andExpect(status().isForbidden());
        mvc.perform(get(BASE).header("Authorization", "Bearer " + otro))
                .andExpect(jsonPath("$[?(@.id == " + id + ")]").isEmpty());
    }

    // ---------- utilidades ----------

    private String vender(VentaJson venta) throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content(venta.json()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private ResultActions anular(String token, long comprobante, String motivo) throws Exception {
        return mvc.perform(post(BASE + "/" + comprobante + "/nota-credito").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"motivo\":\"" + motivo + "\",\"descripcion\":\"Cliente desistió\"}"));
    }

    private static long comprobanteDe(String venta) {
        return ((Number) JsonPath.read(venta, "$.comprobante.id")).longValue();
    }
}
