package pe.edu.tecsup.grifo.playa;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Pruebas del panel de la terminal de playa (prototipo "Terminal de ventas"). Criterios:
 * 1. Muestra al operador con su nombre, su turno y su caja.
 * 2. Ofrece solo los combustibles de la isla de la terminal, con precio vigente y su manguera.
 * 3. Cada surtidor muestra si está disponible y su último despacho de hoy.
 * 4. Solo lo ve quien trabaja en una terminal.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PanelTerminalControllerTest {

    private static final String PANEL = "/api/v1/terminales/actual";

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

    @BeforeEach
    void preparar() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
    }

    @Test
    void elPanelMuestraAlOperadorSuIslaYSusCombustibles() throws Exception {
        mvc.perform(get(PANEL).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operador.nombre").value("Rosa Quispe"))
                .andExpect(jsonPath("$.terminal.codigo").value("V-T1"))
                .andExpect(jsonPath("$.terminal.islaCodigo").value("V-I1"))
                .andExpect(jsonPath("$.turno.nombre").isNotEmpty())
                .andExpect(jsonPath("$.caja").isEmpty())
                .andExpect(jsonPath("$.estacionBloqueada").value(false))
                .andExpect(jsonPath("$.combustibles.length()").value(1))
                .andExpect(jsonPath("$.combustibles[0].nombre").value("Gasohol 90"))
                .andExpect(jsonPath("$.combustibles[0].precio").value(16.50))
                .andExpect(jsonPath("$.combustibles[0].mangueras[0].mangueraId").value(e.manguera))
                .andExpect(jsonPath("$.surtidores.length()").value(1))
                .andExpect(jsonPath("$.surtidores[0].codigo").value("S1-IV-I1"))
                .andExpect(jsonPath("$.surtidores[0].estado").value("DISPONIBLE"))
                .andExpect(jsonPath("$.surtidores[0].ultimoDespacho").isEmpty());
    }

    @Test
    void elCombustibleSinClaveMuestraSuNombreComoNombreCorto() throws Exception {
        mvc.perform(get(PANEL).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.combustibles[0].nombreCorto").value("Gasohol 90"));
    }

    @Test
    void elCombustibleConClaveMuestraElNombreCortoDelCatalogo() throws Exception {
        jdbc.update("UPDATE producto SET combustible_clave = 'GASOHOL_REGULAR' WHERE id = ?", e.producto);
        mvc.perform(get(PANEL).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.combustibles[0].nombre").value("Gasohol 90"))
                .andExpect(jsonPath("$.combustibles[0].nombreCorto").value("Regular"));
    }

    @Test
    void trasVenderMuestraLaCajaYElUltimoDespachoDelSurtidor() throws Exception {
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":200}"));
        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.boleta().importe(e.manguera, "86.40").pago("EFECTIVO", "86.40").json()));

        mvc.perform(get(PANEL).header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.caja.montoInicial").value(200.00))
                .andExpect(jsonPath("$.caja.resumen.ventas").value(1))
                .andExpect(jsonPath("$.caja.efectivoEsperado").value(286.40))
                .andExpect(jsonPath("$.surtidores[0].ultimoDespacho.monto").value(86.40))
                .andExpect(jsonPath("$.surtidores[0].ultimoDespacho.producto").value("Gasohol 90"));
    }

    /** El stock es teórico: sin stock se avisa en la terminal, pero la venta se registra igual. */
    @Test
    void laMangueraDeUnTanqueSinStockSeMarcaYSeSigueVendiendo() throws Exception {
        // el tanque del escenario no tiene ninguna recepción: stock 0
        mvc.perform(get(PANEL).header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.combustibles[0].mangueras[0].sinStock").value(true));

        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":200}"));
        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.boleta().galones(e.manguera, "2").pago("EFECTIVO", "33.00").json()))
                .andExpect(status().isCreated());
        // stock -2: sigue marcada
        mvc.perform(get(PANEL).header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.combustibles[0].mangueras[0].sinStock").value(true));

        // llega justo lo vendido: stock 0, aún sin stock; con algo más deja de marcarse aunque el nivel sea crítico
        recibir("G-1", "2");
        mvc.perform(get(PANEL).header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.combustibles[0].mangueras[0].sinStock").value(true));
        recibir("G-2", "100");
        mvc.perform(get(PANEL).header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.combustibles[0].mangueras[0].sinStock").value(false));
    }

    private void recibir(String guia, String volumen) throws Exception {
        // el administrador entra sin terminal: la de playa la ocupa el operador
        String admin = JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"v.admin\",\"password\":\"" + Escenario.CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString(), "$.token");
        mvc.perform(post("/api/v1/recepciones").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"tanqueId\":" + e.tanque
                        + ",\"guiaRemision\":\"" + guia + "\",\"volumenGal\":" + volumen + "}"))
                .andExpect(status().isCreated());
    }

    @Test
    void unSurtidorSinManguerasOperativasQuedaFueraDeServicio() throws Exception {
        jdbc.update("UPDATE manguera SET activo = false WHERE id = ?", e.manguera);
        mvc.perform(get(PANEL).header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.surtidores[0].estado").value("FUERA_DE_SERVICIO"))
                .andExpect(jsonPath("$.combustibles.length()").value(0));
    }

    @Test
    void soloLoVeQuienTrabajaEnUnaTerminal() throws Exception {
        mvc.perform(get(PANEL).header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.dueno")))
                .andExpect(status().isForbidden());
        String admin = JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"v.admin\",\"password\":\"" + Escenario.CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString(), "$.token");
        mvc.perform(get(PANEL).header("Authorization", "Bearer " + admin)).andExpect(status().isForbidden());
    }
}
