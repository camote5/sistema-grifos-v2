package pe.edu.tecsup.grifo.venta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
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
import pe.edu.tecsup.grifo.prueba.Playa;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/** Una venta igual a otra de la misma caja de hace 120 s o menos pide confirmar (docs/v2/backend.md 4.3). */
@SpringBootTest(properties = "grifo.venta.parecida-segundos=120")
@AutoConfigureMockMvc
@Transactional
class VentaParecidaTest {

    private static final String BASE = "/api/v1/ventas";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String operador;
    private int otraManguera;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        otraManguera = Playa.manguera(jdbc, Playa.surtidor(jdbc, e.isla), e.tanque);
        operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100.00}"))
                .andExpect(status().isCreated());
    }

    private ResultActions enviar(String json) throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions vender(VentaJson venta) throws Exception {
        return enviar(venta.json());
    }

    private long ventas() {
        return jdbc.queryForObject("SELECT count(*) FROM venta WHERE terminal_id = ?", Long.class, e.terminal);
    }

    private long ultimoNumero() {
        return jdbc.queryForObject("SELECT sum(ultimo_numero) FROM serie_comprobante WHERE estacion_id = ?",
                Long.class, e.estacion);
    }

    private long despachos() {
        return jdbc.queryForObject("SELECT count(*) FROM despacho WHERE manguera_id IN (?, ?)", Long.class,
                e.manguera, otraManguera);
    }

    private VentaJson unaDeVeinte() {
        return VentaJson.boleta().importe(e.manguera, "20.00").pago("EFECTIVO", "20.00").sinConfirmar();
    }

    @Test
    void laSegundaIgualRespondeConflictoConLaVentaAnteriorYNoSeGuarda() throws Exception {
        String primera = vender(unaDeVeinte()).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();
        long ventasAntes = ventas();
        long numeroAntes = ultimoNumero();
        long despachosAntes = despachos();

        vender(unaDeVeinte()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.codigo").value("VENTA_PARECIDA"))
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(jsonPath("$.parecida.ventaId").value(((Number) JsonPath.read(primera, "$.id")).intValue()))
                .andExpect(jsonPath("$.parecida.comprobante").value(JsonPath.<String>read(primera, "$.comprobante.numeroCompleto")))
                .andExpect(jsonPath("$.parecida.total").value(20.00))
                .andExpect(jsonPath("$.parecida.fechaHora").isNotEmpty())
                .andExpect(jsonPath("$.parecida.haceSegundos").isNumber());

        assertThat(ventas()).isEqualTo(ventasAntes);
        assertThat(ultimoNumero()).isEqualTo(numeroAntes);
        assertThat(despachos()).isEqualTo(despachosAntes);
    }

    @Test
    void confirmandoGuardaYMarcaLaVenta() throws Exception {
        vender(unaDeVeinte()).andExpect(status().isCreated());
        UUID uuid = UUID.randomUUID();

        vender(unaDeVeinte().conUuid(uuid).confirmaParecida()).andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT confirmo_parecida FROM venta WHERE uuid = ?", Boolean.class, uuid))
                .isTrue();
        assertThat(ventas()).isEqualTo(2);
    }

    @Test
    void unaVentaSinParecidaNoQuedaMarcadaAunqueTraigaLaConfirmacion() throws Exception {
        UUID uuid = UUID.randomUUID();
        vender(unaDeVeinte().conUuid(uuid).confirmaParecida()).andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT confirmo_parecida FROM venta WHERE uuid = ?", Boolean.class, uuid))
                .isFalse();
    }

    @Test
    void elMismoUuidDevuelveLaVentaYaGuardadaSinConflicto() throws Exception {
        UUID uuid = UUID.randomUUID();
        String primera = vender(unaDeVeinte().conUuid(uuid)).andExpect(status().isCreated()).andReturn().getResponse()
                .getContentAsString();

        vender(unaDeVeinte().conUuid(uuid)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(((Number) JsonPath.read(primera, "$.id")).intValue()));
        assertThat(ventas()).isEqualTo(1);
    }

    @Test
    void otraMangueraOtroImporteOOtroMedioNoSeParece() throws Exception {
        vender(unaDeVeinte()).andExpect(status().isCreated());

        vender(VentaJson.boleta().importe(otraManguera, "20.00").pago("EFECTIVO", "20.00").sinConfirmar())
                .andExpect(status().isCreated());
        vender(VentaJson.boleta().importe(e.manguera, "30.00").pago("EFECTIVO", "30.00").sinConfirmar())
                .andExpect(status().isCreated());
        vender(VentaJson.boleta().importe(e.manguera, "20.00").pago("TARJETA", "20.00").sinConfirmar())
                .andExpect(status().isCreated());
    }

    @Test
    void conMasDeLaVentanaDeSegundosYaNoSeParece() throws Exception {
        vender(unaDeVeinte()).andExpect(status().isCreated());
        jdbc.update("UPDATE venta SET fecha_hora = fecha_hora - interval '121 seconds' WHERE terminal_id = ?",
                e.terminal);

        vender(unaDeVeinte()).andExpect(status().isCreated());
    }

    @Test
    void sinoEstaEnLaVentanaMasRecienteSeInformaLaMasNueva() throws Exception {
        vender(unaDeVeinte()).andExpect(status().isCreated());
        jdbc.update("UPDATE venta SET fecha_hora = fecha_hora - interval '90 seconds' WHERE terminal_id = ?",
                e.terminal);
        String reciente = vender(unaDeVeinte().confirmaParecida()).andExpect(status().isCreated()).andReturn()
                .getResponse().getContentAsString();

        vender(unaDeVeinte()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.parecida.ventaId").value(((Number) JsonPath.read(reciente, "$.id")).intValue()));
    }

    @Test
    void lasLineasSeComparanComoConjuntoSinImportarElOrden() throws Exception {
        vender(VentaJson.boleta().importe(e.manguera, "20.00").importe(otraManguera, "10.00")
                .pago("EFECTIVO", "30.00").sinConfirmar()).andExpect(status().isCreated());

        vender(VentaJson.boleta().importe(otraManguera, "10.00").importe(e.manguera, "20.00")
                .pago("EFECTIVO", "30.00").sinConfirmar()).andExpect(status().isConflict());
    }

    @Test
    void unaLineaDeMasONoSeParece() throws Exception {
        vender(VentaJson.boleta().importe(e.manguera, "20.00").importe(e.manguera, "20.00")
                .pago("EFECTIVO", "40.00").sinConfirmar()).andExpect(status().isCreated());

        vender(VentaJson.boleta().importe(e.manguera, "20.00").importe(e.manguera, "20.00")
                .importe(otraManguera, "5.00").pago("EFECTIVO", "45.00").sinConfirmar())
                .andExpect(status().isCreated());
    }

    @Test
    void unPagoMixtoConOtroRepartoNoSeParece() throws Exception {
        vender(VentaJson.boleta().importe(e.manguera, "20.00").pago("EFECTIVO", "12.00").pago("TARJETA", "8.00")
                .sinConfirmar())
                .andExpect(status().isCreated());

        vender(VentaJson.boleta().importe(e.manguera, "20.00").pago("EFECTIVO", "10.00").pago("TARJETA", "10.00")
                .sinConfirmar())
                .andExpect(status().isCreated());
        vender(VentaJson.boleta().importe(e.manguera, "20.00").pago("TARJETA", "8.00").pago("EFECTIVO", "12.00")
                .sinConfirmar())
                .andExpect(status().isConflict());
    }

    @Test
    void laAnteriorAnuladaNoCuenta() throws Exception {
        vender(unaDeVeinte()).andExpect(status().isCreated());
        jdbc.update("UPDATE venta SET estado = 'ANULADA', anulada_en = now(), anulada_por = ?, "
                + "motivo_anulacion = 'prueba' WHERE terminal_id = ?", e.admin, e.terminal);

        vender(unaDeVeinte()).andExpect(status().isCreated());
    }

    @Test
    void sePuedeCompararUnaVentaPorGalonesContraUnaPorImporte() throws Exception {
        vender(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").sinConfirmar())
                .andExpect(status().isCreated());

        // 16.50 de importe a S/ 16.50 el galón: el importe calculado de la línea es el mismo.
        vender(VentaJson.boleta().importe(e.manguera, "16.50").pago("EFECTIVO", "16.50").sinConfirmar())
                .andExpect(status().isConflict()).andExpect(jsonPath("$.codigo").value("VENTA_PARECIDA"));
    }

    @Test
    void otraCajaNoCuenta() throws Exception {
        vender(unaDeVeinte()).andExpect(status().isCreated());
        String otro = Escenario.entrar(mvc, "v.operador2");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + otro)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100.00}"))
                .andExpect(status().isCreated());

        mvc.perform(post(BASE).header("Authorization", "Bearer " + otro).contentType(MediaType.APPLICATION_JSON)
                .content(unaDeVeinte().json())).andExpect(status().isCreated());
    }

    @Test
    void unClienteQueNoConoceLaConfirmacionGuardaLaVentaIgualSinPreguntarNiMarcarla() throws Exception {
        vender(unaDeVeinte()).andExpect(status().isCreated());
        VentaJson sinElCampo = VentaJson.boleta().importe(e.manguera, "20.00").pago("EFECTIVO", "20.00");
        assertThat(sinElCampo.json()).doesNotContain("confirmaParecida");

        vender(sinElCampo).andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("SELECT confirmo_parecida FROM venta WHERE uuid = ?", Boolean.class,
                sinElCampo.uuid())).isFalse();
        assertThat(ventas()).isEqualTo(2);
    }
}
