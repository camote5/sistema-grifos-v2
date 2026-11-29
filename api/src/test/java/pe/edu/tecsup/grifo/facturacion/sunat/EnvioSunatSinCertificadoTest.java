package pe.edu.tecsup.grifo.facturacion.sunat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.tecsup.grifo.facturacion.EmisorComprobantes;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Vender nunca depende del certificado (docs/superpowers/specs/... 6.1) ni de la consulta de SUNAT
 * (6.2): sin certificado la venta se registra y el comprobante espera en cola sin firmar; sin servicio
 * de consulta, uno en duda no se reenvía. Prefijo "z"; borra al final lo que creó.
 */
@SpringBootTest(properties = {"grifo.facturacion.proveedor=sunat", "grifo.sunat.url-consulta="})
@AutoConfigureMockMvc
class EnvioSunatSinCertificadoTest {

    static final SunatDePrueba SUNAT = new SunatDePrueba();

    @DynamicPropertySource
    static void sunat(DynamicPropertyRegistry propiedades) {
        propiedades.add("grifo.sunat.url", () -> SUNAT.url().toString());
        propiedades.add("grifo.sunat.certificado", () -> "/no/existe/certificado.p12");
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private EmisorComprobantes emisor;

    private Escenario e;
    private String operador;
    private boolean empresaPropia;

    @BeforeEach
    void preparar() throws Exception {
        SUNAT.reiniciar();
        empresaPropia = jdbc.update("""
                INSERT INTO empresa (id, ruc, razon_social, direccion_fiscal)
                VALUES (1, '20131312955', 'Grifos de Prueba S.A.C.', 'Av. Principal 100, Lima')
                ON CONFLICT (id) DO NOTHING""") == 1;
        e = Escenario.preparar(jdbc, passwordEncoder, "z", false);
        operador = Escenario.entrar(mvc, "z.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"))
                .andExpect(status().isCreated());
    }

    @AfterEach
    void limpiar() throws InterruptedException {
        Thread.sleep(300);  // que termine el intento en segundo plano
        jdbc.update("DELETE FROM comprobante_archivo WHERE comprobante_id IN (SELECT k.id FROM comprobante k "
                + "JOIN serie_comprobante s ON s.id = k.serie_id WHERE s.estacion_id = ?)", e.estacion);
        e.limpiar(jdbc);
        if (empresaPropia) {
            jdbc.update("DELETE FROM empresa WHERE id = 1");
        }
    }

    @AfterAll
    static void apagar() {
        SUNAT.close();
    }

    @Test
    void ventaSeRegistraAunqueLaFirmaFalle() throws Exception {
        String respuesta = mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VentaJson.boleta().galones(e.manguera, "2").pago("EFECTIVO", "33.00").json()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.comprobante.hash").isEmpty())
                .andReturn().getResponse().getContentAsString();
        long id = ((Number) com.jayway.jsonpath.JsonPath.read(respuesta, "$.comprobante.id")).longValue();
        Thread.sleep(500);

        assertThat(jdbc.queryForObject("SELECT estado FROM comprobante WHERE id = ?", String.class, id))
                .isIn("PENDIENTE", "ENVIADO");
        jdbc.update("UPDATE comprobante SET proximo_intento = now() - interval '1 second' WHERE id = ?", id);
        emisor.procesarCola();
        assertThat(jdbc.queryForObject("SELECT causa_espera FROM comprobante WHERE id = ?", String.class, id))
                .isEqualTo("SIN_FIRMAR");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM comprobante_archivo WHERE comprobante_id = ?",
                Long.class, id)).isZero();
        assertThat(SUNAT.pedidos()).isEmpty();
    }

    @Test
    void enDudaSinConsultaNoReenvia() throws Exception {
        // Este contexto no tiene certificado: se firma con uno de prueba guardando el archivo a mano.
        String respuesta = mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VentaJson.boleta().galones(e.manguera, "2").pago("EFECTIVO", "33.00").json()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = ((Number) com.jayway.jsonpath.JsonPath.read(respuesta, "$.comprobante.id")).longValue();
        Thread.sleep(300);
        jdbc.update("INSERT INTO comprobante_archivo (comprobante_id, nombre, xml, firmado_en) "
                + "VALUES (?, 'z-duda', ?, now())", id, "<Invoice/>".getBytes());
        SUNAT.responderFalla("soap-env:Client.1033", "El comprobante fue registrado previamente con otros datos");
        jdbc.update("UPDATE comprobante SET proximo_intento = now() - interval '1 second' WHERE id = ?", id);
        emisor.procesarCola();

        assertThat(jdbc.queryForObject("SELECT estado FROM comprobante WHERE id = ?", String.class, id))
                .isEqualTo("ENVIADO");
        assertThat(jdbc.queryForObject("SELECT en_duda_desde IS NOT NULL FROM comprobante WHERE id = ?",
                Boolean.class, id)).isTrue();
        assertThat(jdbc.queryForObject("SELECT causa_espera FROM comprobante WHERE id = ?", String.class, id))
                .isEqualTo("EN_DUDA");
        int envios = SUNAT.enviosDe("z-duda.zip");
        assertThat(envios).isEqualTo(1);

        jdbc.update("UPDATE comprobante SET proximo_intento = now() - interval '1 second' WHERE id = ?", id);
        emisor.procesarCola();
        assertThat(SUNAT.enviosDe("z-duda.zip")).isEqualTo(envios);
        assertThat(SUNAT.pedidos()).hasSize(1);
    }
}
