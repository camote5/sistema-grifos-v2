package pe.edu.tecsup.grifo.venta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
 * Pruebas de la venta en la terminal (v2, docs/v2/backend.md 4.3). Criterios:
 * 1. Se vende por galones o por importe; la API calcula total, gravada e IGV con el precio vigente.
 * 2. Primero se guarda y luego se emite: el comprobante sale con su número y, si el PSE acepta, con
 *    hash y QR. Si el PSE no responde, la venta igual queda registrada.
 * 3. Reenviar el mismo uuid no duplica la venta, el despacho ni el comprobante.
 * 4. Atomicidad: está en VentaAtomicaTest, con transacciones reales.
 * 5. Reglas del comprobante: factura con RUC válido; boleta identificada desde S/ 700.
 * 6. Solo se vende desde una terminal, con la caja abierta, en mangueras de la isla de la terminal.
 *
 * Precio de prueba: 16.50 por galón. 10 galones = S/ 165.00 = 139.83 gravada + 25.17 IGV.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class VentaControllerTest {

    private static final String BASE = "/api/v1/ventas";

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

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        abrirCaja(operador, "100.00").andExpect(status().isCreated());
    }

    @BeforeEach
    @AfterEach
    void reiniciarPse() {
        pse.reiniciar();
    }

    // ---------- 1 y 2. montos y emisión ----------

    @Test
    void unaVentaPorGalonesCalculaMontosYSaleAceptadaConHashYQr() throws Exception {
        vender(operador, VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value(165.00))
                .andExpect(jsonPath("$.gravada").value(139.83))
                .andExpect(jsonPath("$.igv").value(25.17))
                .andExpect(jsonPath("$.estado").value("EMITIDA"))
                .andExpect(jsonPath("$.terminalCodigo").value("V-T1"))
                .andExpect(jsonPath("$.operador").value("v.operador"))
                .andExpect(jsonPath("$.operadorNombre").value("Rosa Quispe"))
                .andExpect(jsonPath("$.items[0].galones").value(10.000))
                .andExpect(jsonPath("$.items[0].precioUnitario").value(16.50))
                .andExpect(jsonPath("$.items[0].isla").value("V-I1"))
                .andExpect(jsonPath("$.pagos[0].medio").value("EFECTIVO"))
                .andExpect(jsonPath("$.comprobante.tipoDescripcion").value("BOLETA"))
                .andExpect(jsonPath("$.comprobante.serie").value(e.serieBoleta))
                .andExpect(jsonPath("$.comprobante.estado").value("ACEPTADO"))
                .andExpect(jsonPath("$.comprobante.hash").isNotEmpty())
                .andExpect(jsonPath("$.comprobante.qr").value(org.hamcrest.Matchers.startsWith("20131312955|03|" + e.serieBoleta + "|")))
                .andExpect(jsonPath("$.comprobante.clienteTipoDocumento").isEmpty());
    }

    @Test
    void unaVentaPorImporteCalculaLosGalones() throws Exception {
        vender(operador, VentaJson.boleta().importe(e.manguera, "20.00").pago("EFECTIVO", "20.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.total").value(20.00))
                .andExpect(jsonPath("$.items[0].galones").value(1.212))
                .andExpect(jsonPath("$.gravada").value(16.95))
                .andExpect(jsonPath("$.igv").value(3.05));
    }

    @Test
    void elDespachoQuedaRegistradoConElTrabajadorYDescuentaStock() throws Exception {
        vender(operador, VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"));
        mvc.perform(get("/api/v1/tanques/" + e.tanque + "/stock").header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.despachadoGal").value(10.000));
        mvc.perform(get("/api/v1/despachos").param("mangueraId", String.valueOf(e.manguera))
                        .header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$[0].trabajador").value("Rosa Quispe"))
                .andExpect(jsonPath("$[0].monto").value(165.00));
    }

    @Test
    void siElPseNoRespondeLaVentaIgualQuedaRegistradaYElComprobanteEnCola() throws Exception {
        pse.cambiarModo(PseSimulado.Modo.SIN_CONEXION);
        vender(operador, VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("EMITIDA"))
                .andExpect(jsonPath("$.comprobante.estado").value("ENVIADO"))
                .andExpect(jsonPath("$.comprobante.intentos").value(1))
                .andExpect(jsonPath("$.comprobante.proximoIntento").isNotEmpty())
                .andExpect(jsonPath("$.comprobante.mensajeRespuesta").value("Sin conexión con el PSE (simulado)"))
                .andExpect(jsonPath("$.comprobante.hash").isEmpty());
    }

    @Test
    void unRechazoDelPseNoAnulaLaVenta() throws Exception {
        pse.cambiarModo(PseSimulado.Modo.RECHAZAR);
        vender(operador, VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.estado").value("EMITIDA"))
                .andExpect(jsonPath("$.comprobante.estado").value("RECHAZADO"))
                .andExpect(jsonPath("$.comprobante.codigoRespuesta").value("2800"));
    }

    @Test
    void dosVentasSeguidasTomanNumerosConsecutivos() throws Exception {
        int primero = numeroDe(vender(operador, VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50")));
        int segundo = numeroDe(vender(operador, VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50")));
        assertThat(segundo).isEqualTo(primero + 1);
    }

    // ---------- 3. idempotencia ----------

    @Test
    void reenviarElMismoUuidDevuelveLaVentaSinDuplicarNada() throws Exception {
        VentaJson venta = VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00");
        long id = idDe(vender(operador, venta).andExpect(status().isCreated()));
        vender(operador, venta).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id));

        em.flush();
        assertThat(contar("SELECT count(*) FROM venta WHERE uuid = ?", venta.uuid())).isEqualTo(1);
        assertThat(contar("SELECT count(*) FROM despacho WHERE manguera_id = ?", e.manguera)).isEqualTo(1);
        assertThat(contar("SELECT count(*) FROM comprobante WHERE venta_id = ?", id)).isEqualTo(1);
    }

    @Test
    void otroOperadorNoPuedeReusarElUuidDeUnaVentaAjena() throws Exception {
        VentaJson venta = VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50");
        vender(operador, venta).andExpect(status().isCreated());
        String otro = Escenario.entrar(mvc, "v.operador2");
        abrirCaja(otro, "50.00");
        vender(otro, venta).andExpect(status().isConflict());
    }

    // ---------- pagos ----------

    @Test
    void unPagoMixtoDebeSumarElTotalSinRepetirMedio() throws Exception {
        vender(operador, VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "100.00").pago("TARJETA", "65.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.pagos.length()").value(2));
        vender(operador, VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "100.00").pago("EFECTIVO", "65.00"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El medio de pago EFECTIVO está repetido"));
    }

    @Test
    void galonesEImporteJuntosOAusentesSeRechazan() throws Exception {
        String ambos = "{\"uuid\":\"" + UUID.randomUUID() + "\",\"comprobante\":\"BOLETA\",\"items\":[{\"mangueraId\":"
                + e.manguera + ",\"galones\":1,\"importe\":16.50}],\"pagos\":[{\"medio\":\"EFECTIVO\",\"monto\":16.50}]}";
        mvc.perform(post(BASE).header("Authorization", "Bearer " + operador).contentType(MediaType.APPLICATION_JSON)
                        .content(ambos))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("En cada despacho indica los galones o el importe, no ambos"));
    }

    // ---------- 5. reglas del comprobante ----------

    @Test
    void laFacturaExigeUnRucValidoYSaleConSerieF() throws Exception {
        vender(operador, VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00")
                        .cliente("DNI", "12345678", "Ana Torres"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.comprobante.clienteTipoDocumento").value("DNI"));
        vender(operador, VentaJson.factura("20131312954", "Transportes SAC").galones(e.manguera, "10")
                        .pago("EFECTIVO", "165.00"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El número de RUC del cliente no es válido"));
        String sinRuc = VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00")
                .cliente("DNI", "12345678", "Ana").json().replace("BOLETA", "FACTURA");
        mvc.perform(post(BASE).header("Authorization", "Bearer " + operador).contentType(MediaType.APPLICATION_JSON)
                        .content(sinRuc))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La factura requiere el RUC del cliente"));

        vender(operador, VentaJson.factura("20131312955", "Transportes del Sur SAC").galones(e.manguera, "10")
                        .pago("EFECTIVO", "165.00"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.comprobante.serie").value(e.serieFactura))
                .andExpect(jsonPath("$.comprobante.clienteNumeroDocumento").value("20131312955"))
                // La razón social sale de SUNAT (proveedor simulado), no de lo que envió la terminal.
                .andExpect(jsonPath("$.comprobante.clienteNombre").value("EMPRESA DE PRUEBA 20131312955 S.A.C."));
    }

    /** Valores límite del monto desde el que la boleta debe identificar al cliente (S/ 700.00). */
    @ParameterizedTest(name = "boleta sin documento por S/ {0} → {1}")
    @CsvSource({"699.99, 201", "700.00, 422", "700.01, 422"})
    void laBoletaSinDocumentoTieneUnTope(String importe, int esperado) throws Exception {
        vender(operador, VentaJson.boleta().importe(e.manguera, importe).pago("EFECTIVO", importe))
                .andExpect(status().is(esperado));
    }

    @Test
    void desdeElTopeLaBoletaConDniSiSeEmite() throws Exception {
        vender(operador, VentaJson.boleta().importe(e.manguera, "800.00").pago("EFECTIVO", "800.00")
                        .cliente("DNI", "12345678", "Ana Torres"))
                .andExpect(status().isCreated());
        vender(operador, VentaJson.boleta().importe(e.manguera, "800.00").pago("EFECTIVO", "800.00")
                        .cliente("DNI", "1234", "Ana Torres"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El número de DNI del cliente no es válido"));
    }

    // ---------- 6. dónde y quién vende ----------

    @Test
    void sinCajaAbiertaNoSeVende() throws Exception {
        String otro = Escenario.entrar(mvc, "v.operador2");
        vender(otro, VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Abre tu caja antes de vender"));
    }

    @Test
    void unPagoQueNoSumaElTotalResponde422ConUnCodigoEstable() throws Exception {
        // La terminal reconoce el cambio de precio por el código, no por el texto del mensaje.
        vender(operador, VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "100.00"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Los pagos suman S/ 100.00 y la venta es de S/ 165.00"))
                .andExpect(jsonPath("$.codigo").value("PAGOS_NO_SUMAN"));
    }

    @Test
    void laTerminalDePlayaSoloVendeLasManguerasDeSuIsla() throws Exception {
        vender(operador, VentaJson.boleta().galones(e.mangueraOtraIsla, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "La manguera 1 del surtidor S1-IV-I2 es de la isla V-I2; esta terminal atiende la isla V-I1"));
    }

    @Test
    void unaMangueraFueraDeServicioNoVende() throws Exception {
        jdbc.update("UPDATE manguera SET activo = false WHERE id = ?", e.manguera);
        vender(operador, VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La manguera 1 del surtidor S1-IV-I1 está fuera de servicio"));
    }

    @Test
    void despuesDeSalirElTokenYaNoVende() throws Exception {
        mvc.perform(post("/api/v1/auth/salir").header("Authorization", "Bearer " + operador))
                .andExpect(status().isNoContent());
        vender(operador, VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Tu sesión en esta terminal ya se cerró; vuelve a iniciar sesión"));
    }

    @Test
    void elDuenoNoVendeYElAdministradorSinTerminalTampoco() throws Exception {
        String dueno = Escenario.entrar(mvc, "v.dueno");
        vender(dueno, VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isForbidden());
        String admin = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"v.admin\",\"password\":\"" + Escenario.CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString();
        vender(JsonPath.read(admin, "$.token"), VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Esta operación se hace desde una terminal registrada"));
    }

    @Test
    void elOperadorSoloVeSusVentasYElDuenoLasVeTodas() throws Exception {
        long id = idDe(vender(operador, VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50")));
        String otro = Escenario.entrar(mvc, "v.operador2");
        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + otro)).andExpect(status().isForbidden());
        mvc.perform(get(BASE).header("Authorization", "Bearer " + otro))
                .andExpect(jsonPath("$[?(@.id == " + id + ")]").isEmpty());
        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.dueno")))
                .andExpect(status().isOk());
    }

    // ---------- utilidades ----------

    private ResultActions abrirCaja(String token, String monto) throws Exception {
        return mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":" + monto + "}"));
    }

    private ResultActions vender(String token, VentaJson venta) throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content(venta.json()));
    }

    private static long idDe(ResultActions resultado) throws Exception {
        return ((Number) JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), "$.id")).longValue();
    }

    private static int numeroDe(ResultActions resultado) throws Exception {
        return JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), "$.comprobante.numero");
    }

    private long contar(String sql, Object... argumentos) {
        return jdbc.queryForObject(sql, Long.class, argumentos);
    }
}
