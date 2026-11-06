package pe.edu.tecsup.grifo.venta;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Atomicidad de la venta con transacciones reales (sin @Transactional en la prueba: cada petición
 * hace su propio commit o rollback, como en producción). Criterios:
 * 1. Si una regla falla, no queda ni el despacho ni la venta, y el número de serie no se consume.
 * 2. Si el crédito no alcanza, tampoco: el saldo del cliente queda igual.
 * 3. Ventas simultáneas reciben números distintos y consecutivos, sin huecos ni repetidos.
 *
 * Usa el prefijo "a" y borra al final todo lo que creó.
 */
@SpringBootTest
@AutoConfigureMockMvc
class VentaAtomicaTest {

    private static final String RUC_CLIENTE = "20555555556";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String operador;
    private int numeroInicial;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder, "a", false);
        numeroInicial = ultimoNumero();
        operador = Escenario.entrar(mvc, "a.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"))
                .andExpect(status().isCreated());
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM unidad_cliente WHERE cliente_id IN (SELECT id FROM cliente WHERE ruc = ?)", RUC_CLIENTE);
        jdbc.update("DELETE FROM cliente WHERE ruc = ?", RUC_CLIENTE);
        e.limpiar(jdbc);
    }

    @Test
    void siUnaReglaFallaNoQuedaNadaNiSeConsumeElNumero() throws Exception {
        vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "100.00"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Los pagos suman S/ 100.00 y la venta es de S/ 165.00"));

        assertThat(despachos()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM venta WHERE terminal_id = ?", Long.class, e.terminal))
                .isZero();
        assertThat(ultimoNumero()).isEqualTo(numeroInicial);
    }

    @Test
    void siElCreditoNoAlcanzaNoQuedaNadaYElSaldoNoCambia() throws Exception {
        int cliente = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito) "
                + "VALUES (?, 'Transportes Atómicos SAC', 100) RETURNING id", Integer.class, RUC_CLIENTE);
        int unidad = jdbc.queryForObject("INSERT INTO unidad_cliente (cliente_id, placa) VALUES (?, 'ATO001') "
                + "RETURNING id", Integer.class, cliente);

        vender(VentaJson.factura(RUC_CLIENTE, "Transportes Atómicos SAC").galones(e.manguera, "10")
                        .pago("CREDITO", "165.00").aCreditoDe(cliente).unidad(unidad, 1000))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "El crédito disponible de Transportes Atómicos SAC es S/ 100.00; la venta a crédito es de S/ 165.00"));

        assertThat(jdbc.queryForObject("SELECT saldo_pendiente FROM cliente WHERE id = ?", String.class, cliente))
                .isEqualTo("0.00");
        assertThat(despachos()).isZero();
        assertThat(ultimoNumero()).isEqualTo(numeroInicial);
    }

    @Test
    void ventasSimultaneasRecibenNumerosDistintosYConsecutivos() throws Exception {
        int cantidad = 8;
        ExecutorService hilos = Executors.newFixedThreadPool(cantidad);
        List<Future<MockHttpServletResponse>> respuestas = new ArrayList<>();
        for (int i = 0; i < cantidad; i++) {
            Callable<MockHttpServletResponse> venta = () -> vender(
                    VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50")).andReturn().getResponse();
            respuestas.add(hilos.submit(venta));
        }
        List<Integer> numeros = new ArrayList<>();
        for (Future<MockHttpServletResponse> respuesta : respuestas) {
            MockHttpServletResponse r = respuesta.get();
            assertThat(r.getStatus()).as(r.getContentAsString()).isEqualTo(201);
            numeros.add(JsonPath.read(r.getContentAsString(), "$.comprobante.numero"));
        }
        hilos.shutdown();

        assertThat(numeros).doesNotHaveDuplicates()
                .containsExactlyInAnyOrderElementsOf(
                        java.util.stream.IntStream.rangeClosed(numeroInicial + 1, numeroInicial + cantidad).boxed()
                                .toList());
        assertThat(despachos()).isEqualTo(cantidad);
    }

    private ResultActions vender(VentaJson venta) throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content(venta.json()));
    }

    private long despachos() {
        return jdbc.queryForObject("SELECT count(*) FROM despacho WHERE manguera_id = ?", Long.class, e.manguera);
    }

    private int ultimoNumero() {
        return jdbc.queryForObject("SELECT ultimo_numero FROM serie_comprobante WHERE serie = ?", Integer.class,
                e.serieBoleta);
    }
}
