package pe.edu.tecsup.grifo.cliente;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
 * Pruebas de clientes (v2). Criterios:
 * 1. El administrador registra clientes con crédito; el RUC debe ser válido y único.
 * 2. El límite no puede quedar por debajo de la deuda.
 * 3. Autocompletar en la terminal: valida el documento y trae el nombre de un cliente registrado o
 *    de la última factura emitida a ese documento.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ClienteControllerTest {

    private static final String BASE = "/api/v1/clientes";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    private Escenario e;
    private String admin;
    private String operador;

    @BeforeEach
    void preparar() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
        operador = Escenario.entrar(mvc, "v.operador");
    }

    @Test
    void elAdministradorRegistraUnClienteConRucValidoYUnico() throws Exception {
        crear("20555555556", "500").andExpect(status().isCreated())
                .andExpect(jsonPath("$.disponible").value(500.00));
        crear("20555555556", "500").andExpect(status().isConflict());
        crear("20555555557", "500").andExpect(status().isUnprocessableContent());
        mvc.perform(post(BASE).header("Authorization", "Bearer " + operador).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ruc\":\"20600000005\",\"razonSocial\":\"X\",\"limiteCredito\":1}"))
                .andExpect(status().isForbidden());
    }

    /** Autocompletar: formato del documento y de dónde sale el nombre. */
    @ParameterizedTest(name = "{0} → válido {1}")
    @CsvSource({"20555555556, RUC, true", "20555555557, RUC, false", "12345678, DNI, true", "1234, CE, false"})
    void validaElDocumentoAlEscribirlo(String numero, String tipo, boolean valido) throws Exception {
        mvc.perform(get(BASE + "/documento/" + numero).header("Authorization", "Bearer " + operador))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipoDocumento").value(tipo))
                .andExpect(jsonPath("$.valido").value(valido))
                .andExpect(jsonPath("$.fuente").isEmpty());
    }

    @Test
    void traeElNombreDeUnClienteRegistradoODeUnaFacturaAnterior() throws Exception {
        crear("20555555556", "500");
        mvc.perform(get(BASE + "/documento/20555555556").header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.fuente").value("CLIENTE"))
                .andExpect(jsonPath("$.nombre").value("Transportes Andinos SAC"))
                .andExpect(jsonPath("$.creditoDisponible").value(500.00));

        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":0}"));
        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.factura("20131312955", "Transportes del Sur SAC").galones(e.manguera, "1")
                        .pago("EFECTIVO", "16.50").json()));
        mvc.perform(get(BASE + "/documento/20131312955").header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.fuente").value("COMPROBANTE"))
                .andExpect(jsonPath("$.nombre").value("Transportes del Sur SAC"))
                .andExpect(jsonPath("$.clienteCreditoId").isEmpty());
    }

    @Test
    void elLimiteNoBajaDeLaDeuda() throws Exception {
        int id = com.jayway.jsonpath.JsonPath.read(crear("20555555556", "500").andReturn().getResponse()
                .getContentAsString(), "$.id");
        em.flush();
        jdbc.update("UPDATE cliente SET saldo_pendiente = 300 WHERE id = ?", id);
        em.clear();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(BASE + "/" + id)
                        .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"razonSocial\":\"Transportes Andinos SAC\",\"limiteCredito\":200,\"activo\":true}"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El límite de crédito no puede ser menor que la deuda actual (S/ 300.00)"));
    }

    private ResultActions crear(String ruc, String limite) throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"ruc\":\"" + ruc + "\",\"razonSocial\":\"Transportes Andinos SAC\",\"limiteCredito\":"
                        + limite + "}"));
    }
}
