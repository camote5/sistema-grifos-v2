package pe.edu.tecsup.grifo.novedad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doNothing;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.tecsup.grifo.aviso.EventosDeOperacion;
import pe.edu.tecsup.grifo.inventario.StockService;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Tanque sin stock (docs/v2/backend.md 4.29), con commits reales. El oyente despacha la revisión en un hilo propio;
 * para que el resultado no dependa del tiempo, aquí no la despacha y las pruebas llaman a la revisión síncrona. Solo
 * la última deja al oyente despacharla de verdad (por eso enciende la revisión, apagada en las demás pruebas). Usa el
 * prefijo "t" y borra todo al final.
 */
@SpringBootTest(properties = "grifo.novedades.revisar-stock=true")
@AutoConfigureMockMvc
class TanqueSinStockTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @MockitoSpyBean
    private OyenteDeNovedades oyente;
    @MockitoSpyBean
    private StockService stock;

    private Escenario e;
    private String operador;
    private long inicio;

    @BeforeEach
    void preparar() throws Exception {
        doNothing().when(oyente).alRegistrarVenta(any());
        inicio = jdbc.queryForObject("SELECT COALESCE(max(id), 0) FROM novedad", Long.class);
        e = Escenario.preparar(jdbc, passwordEncoder, "t", false);
        operador = Escenario.entrar(mvc, "t.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}")).andExpect(status().isCreated());
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM novedad WHERE id > ?", inicio);
        jdbc.update("DELETE FROM recepcion_cisterna WHERE tanque_id = ?", e.tanque);
        e.limpiar(jdbc);
    }

    @Test
    void laVentaQueDejaElTanqueEnCeroDejaUnaNovedad() throws Exception {
        int recepcion = recibir("10");

        oyente.revisarStock(vender("10"));

        List<Map<String, Object>> filas = nuevas();
        assertThat(filas).hasSize(1);
        Map<String, Object> fila = filas.getFirst();
        assertThat(fila.get("tipo")).isEqualTo("tanque_sin_stock");
        assertThat(fila.get("autor")).isNull();
        assertThat(fila.get("clave")).isEqualTo("tanque_sin_stock:" + e.tanque + ":" + recepcion);
        String datos = (String) fila.get("datos");
        assertThat(JsonPath.<String>read(datos, "$.tanque")).isEqualTo("T-TQ");
        assertThat(JsonPath.<String>read(datos, "$.combustible")).isEqualTo("Gasohol 90");
    }

    @Test
    void lasVentasSiguientesConElTanqueEnNegativoNoDejanOtra() throws Exception {
        recibir("10");
        oyente.revisarStock(vender("10"));

        oyente.revisarStock(vender("5"));
        oyente.revisarStock(vender("3"));

        assertThat(nuevas()).hasSize(1);
    }

    @Test
    void trasUnaRecepcionElTanqueVuelveAAvisarSiSeVacia() throws Exception {
        int primera = recibir("10");
        oyente.revisarStock(vender("10"));
        int segunda = recibir("20");

        oyente.revisarStock(vender("15"));
        assertThat(nuevas()).hasSize(1);
        oyente.revisarStock(vender("5"));

        assertThat(nuevas()).extracting(f -> f.get("clave")).containsExactly(
                "tanque_sin_stock:" + e.tanque + ":" + primera, "tanque_sin_stock:" + e.tanque + ":" + segunda);
    }

    @Test
    void dosVentasALaVezQueCruzanElCeroDejanUnaSolaNovedad() throws Exception {
        recibir("15");
        long una = vender("10");
        long otra = vender("8");
        CyclicBarrier largada = new CyclicBarrier(2);

        // Dos hilos propios, no el pool común: con 2 CPU (el CI) su paralelismo es 1 y la segunda nunca llegaría a la
        // largada mientras la primera la espera.
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            CompletableFuture<Void> primera = CompletableFuture.runAsync(() -> aLaVez(largada, una), hilos);
            CompletableFuture<Void> segunda = CompletableFuture.runAsync(() -> aLaVez(largada, otra), hilos);
            CompletableFuture.allOf(primera, segunda).get(10, TimeUnit.SECONDS);
        } finally {
            hilos.shutdownNow();
        }

        assertThat(jdbc.queryForObject("SELECT count(*) FROM novedad WHERE id > ? AND clave LIKE ?", Integer.class,
                inicio, "tanque_sin_stock:" + e.tanque + ":%")).isEqualTo(1);
    }

    @Test
    void unaVentaConStockDeSobraNoDejaNovedad() throws Exception {
        recibir("100");

        oyente.revisarStock(vender("10"));

        assertThat(nuevas()).isEmpty();
    }

    @Test
    void laVentaRespondeAunqueElCalculoDeStockFalle() throws Exception {
        doCallRealMethod().when(oyente).alRegistrarVenta(any());
        CountDownLatch calculado = new CountDownLatch(1);
        AtomicReference<Thread> hilo = new AtomicReference<>();
        doAnswer(invocacion -> {
            hilo.set(Thread.currentThread());
            calculado.countDown();
            throw new IllegalStateException("stock roto");
        }).when(stock).calcularStock(anyInt());

        long venta = vender("10");

        assertThat(calculado.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(hilo.get()).isNotSameAs(Thread.currentThread());
        assertThat(hilo.get().isVirtual()).isTrue();
        assertThatCode(() -> oyente.revisarStock(venta)).doesNotThrowAnyException();
        assertThat(nuevas()).isEmpty();
    }

    // ---------- ayudas ----------

    private List<Map<String, Object>> nuevas() {
        return jdbc.queryForList("SELECT id, tipo, autor, clave, datos::text AS datos FROM novedad WHERE id > ? ORDER BY id",
                inicio);
    }

    private int recibir(String galones) {
        return jdbc.queryForObject("INSERT INTO recepcion_cisterna (tanque_id, guia_remision, volumen_gal, fecha_hora,"
                + " registrado_por) VALUES (?, ?, ?, now() - interval '1 hour', ?) RETURNING id", Integer.class,
                e.tanque, "T-" + System.nanoTime(), new BigDecimal(galones), e.admin);
    }

    /** Vende los galones pedidos en efectivo; devuelve el id de la venta. */
    private long vender(String galones) throws Exception {
        String monto = new BigDecimal(galones).multiply(Escenario.PRECIO).setScale(2).toPlainString();
        String venta = mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VentaJson.boleta().galones(e.manguera, galones).pago("EFECTIVO", monto).json()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(venta, "$.id")).longValue();
    }

    private void aLaVez(CyclicBarrier largada, long venta) {
        try {
            largada.await(5, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
        oyente.revisarStock(venta);
    }
}
