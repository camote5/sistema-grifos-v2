package pe.edu.tecsup.grifo.facturacion.sunat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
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
import org.springframework.test.web.servlet.MvcResult;
import pe.edu.tecsup.grifo.facturacion.EmisorComprobantes;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Firma al vender y envío a SUNAT en segundo plano (docs/superpowers/specs/2026-11-03-emisor-see-sunat-design.md
 * 6.1 y 6.2), con transacciones reales (sin @Transactional: el envío corre en otro hilo) contra un SUNAT
 * de prueba local. Usa el prefijo "s" y borra al final todo lo que creó.
 */
@SpringBootTest(properties = "grifo.facturacion.proveedor=sunat")
@AutoConfigureMockMvc
class EnvioSunatTest {

    static final String CLAVE = "clave-prueba";
    static final SunatDePrueba SUNAT = new SunatDePrueba();
    static final Path CERTIFICADO;

    static {
        try {
            CERTIFICADO = CertificadoDePrueba.generar(Files.createTempDirectory("grifo-sunat"), CLAVE, 30);
        } catch (Exception error) {
            throw new IllegalStateException(error);
        }
    }

    @DynamicPropertySource
    static void sunat(DynamicPropertyRegistry propiedades) {
        propiedades.add("grifo.sunat.url", () -> SUNAT.url().toString());
        propiedades.add("grifo.sunat.url-consulta", () -> SUNAT.url().toString());
        propiedades.add("grifo.sunat.certificado", CERTIFICADO::toString);
        propiedades.add("grifo.sunat.certificado-clave", () -> CLAVE);
        propiedades.add("grifo.sunat.tiempo-respuesta", () -> "10s");
    }

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private EmisorComprobantes emisor;
    @Autowired
    private pe.edu.tecsup.grifo.facturacion.ComprobanteService comprobantes;
    @Autowired
    private io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry cortacircuitos;

    private Escenario e;
    private String operador;
    private boolean empresaPropia;

    @BeforeEach
    void preparar() throws Exception {
        SUNAT.reiniciar();
        // el contexto se reutiliza: una prueba que simula a SUNAT caído no debe dejar el cortacircuito abierto a la siguiente
        cortacircuitos.circuitBreaker("sunat").reset();
        empresaPropia = jdbc.update("""
                INSERT INTO empresa (id, ruc, razon_social, direccion_fiscal)
                VALUES (1, '20131312955', 'Grifos de Prueba S.A.C.', 'Av. Principal 100, Lima')
                ON CONFLICT (id) DO NOTHING""") == 1;
        e = Escenario.preparar(jdbc, passwordEncoder, "s", false);
        operador = Escenario.entrar(mvc, "s.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"))
                .andExpect(status().isCreated());
    }

    @AfterEach
    void limpiar() {
        esperar(() -> !enviando(), Duration.ofSeconds(15));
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
    void laVentaNoEsperaASunat() throws Exception {
        SUNAT.demorar(Duration.ofSeconds(4));
        long inicio = System.nanoTime();
        MvcResult venta = vender().andExpect(status().isCreated())
                .andExpect(jsonPath("$.comprobante.estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.comprobante.hash").isNotEmpty())
                .andExpect(jsonPath("$.comprobante.qr").isNotEmpty()).andReturn();
        assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(2));

        long id = comprobanteDe(venta);
        String hash = JsonPath.read(venta.getResponse().getContentAsString(), "$.comprobante.hash");
        esperar(() -> "ACEPTADO".equals(estado(id)), Duration.ofSeconds(10));
        assertThat(jdbc.queryForObject("SELECT hash FROM comprobante WHERE id = ?", String.class, id)).isEqualTo(hash);
        assertThat(jdbc.queryForObject("SELECT cdr IS NOT NULL FROM comprobante_archivo WHERE comprobante_id = ?",
                Boolean.class, id)).isTrue();
    }

    @Test
    void elTicketYSunatTienenElMismoXml() throws Exception {
        long id = comprobanteDe(vender().andExpect(status().isCreated()).andReturn());
        esperar(() -> "ACEPTADO".equals(estado(id)), Duration.ofSeconds(10));
        Map<String, Object> archivo = jdbc.queryForMap(
                "SELECT nombre, xml FROM comprobante_archivo WHERE comprobante_id = ?", id);
        byte[] guardado = (byte[]) archivo.get("xml");
        assertThat(SUNAT.xmlRecibidos(archivo.get("nombre") + ".zip")).singleElement().isEqualTo(guardado);
        assertThat(new Xml(guardado).texto("//ds:DigestValue"))
                .isEqualTo(jdbc.queryForObject("SELECT hash FROM comprobante WHERE id = ?", String.class, id));
        assertThat(jdbc.queryForObject("SELECT enlace_xml FROM comprobante WHERE id = ?", String.class, id))
                .isEqualTo("/api/v1/comprobantes/" + id + "/xml");
        assertThat(jdbc.queryForObject("SELECT enlace_cdr FROM comprobante WHERE id = ?", String.class, id))
                .isEqualTo("/api/v1/comprobantes/" + id + "/cdr");
    }

    @Test
    void reintentoMandaElMismoXml() throws Exception {
        SUNAT.responderTexto(502, "<html>Mantenimiento</html>");
        SUNAT.responderCdr("0", "aceptada", List.of());
        SUNAT.consultaSinCdr("0011", "El comprobante de pago electronico no existe");
        long id = comprobanteDe(vender().andExpect(status().isCreated()).andReturn());
        // Que SUNAT recibiera el pedido no basta: el envío en segundo plano todavía puede estar registrando
        // la respuesta con la fila bloqueada, y la cola (SKIP LOCKED) la saltaría. Se espera a que lo registre.
        esperar(() -> !enviando() && SUNAT.pedidos().size() == 1 && jdbc.queryForObject(
                "SELECT mensaje_respuesta IS NOT NULL FROM comprobante WHERE id = ?", Boolean.class, id),
                Duration.ofSeconds(10));
        assertThat(estado(id)).isEqualTo("ENVIADO");

        jdbc.update("UPDATE comprobante SET proximo_intento = now() - interval '1 second' WHERE id = ?", id);
        emisor.procesarCola();

        assertThat(estado(id)).isEqualTo("ACEPTADO");
        String nombre = jdbc.queryForObject("SELECT nombre FROM comprobante_archivo WHERE comprobante_id = ?",
                String.class, id);
        List<byte[]> recibidos = SUNAT.xmlRecibidos(nombre + ".zip");
        assertThat(recibidos).hasSize(2);
        assertThat(recibidos.get(1)).isEqualTo(recibidos.get(0));
    }

    @Test
    void enDudaSeResuelveConLaConsulta() throws Exception {
        SUNAT.responderFalla("soap-env:Client.1033", "El comprobante fue registrado previamente con otros datos");
        SUNAT.consultaConCdr("0", "La Factura ha sido aceptada");
        long id = comprobanteDe(venderFactura().andExpect(status().isCreated()).andReturn());
        esperar(() -> "ACEPTADO".equals(estado(id)), Duration.ofSeconds(10));
        assertThat(jdbc.queryForObject("SELECT en_duda_desde IS NULL FROM comprobante WHERE id = ?", Boolean.class, id))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT hash IS NOT NULL FROM comprobante WHERE id = ?", Boolean.class, id))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT cdr IS NOT NULL FROM comprobante_archivo WHERE comprobante_id = ?",
                Boolean.class, id)).isTrue();
    }

    @Test
    void envioEnSegundoPlanoYColaNoDuplican() throws Exception {
        SUNAT.demorar(Duration.ofSeconds(2));
        long id = comprobanteDe(vender().andExpect(status().isCreated()).andReturn());
        CompletableFuture<Integer> cola = CompletableFuture.supplyAsync(emisor::procesarCola);
        cola.join();
        esperar(() -> "ACEPTADO".equals(estado(id)), Duration.ofSeconds(10));
        String nombre = jdbc.queryForObject("SELECT nombre FROM comprobante_archivo WHERE comprobante_id = ?",
                String.class, id);
        assertThat(SUNAT.enviosDe(nombre + ".zip")).isEqualTo(1);
    }

    /**
     * La cola corre mientras se vende y firma: nunca dos envíos del mismo comprobante, ni un estado
     * pisado (de vuelta a PENDIENTE con intentos en 0) por la firma de la venta.
     */
    @Test
    void laColaYLaFirmaAlVenderNoChocan() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean seguir = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.atomic.AtomicReference<Throwable> fallaDeLaCola = new java.util.concurrent.atomic.AtomicReference<>();
        Thread cola = new Thread(() -> {
            while (seguir.get()) {
                try {
                    emisor.procesarCola();
                } catch (Throwable error) {
                    fallaDeLaCola.compareAndSet(null, error);
                }
            }
        });
        cola.start();
        List<Long> ids = new java.util.ArrayList<>();
        try {
            for (int i = 0; i < 15; i++) {
                ids.add(comprobanteDe(vender().andExpect(status().isCreated()).andReturn()));
            }
            esperar(() -> ids.stream().allMatch(id -> "ACEPTADO".equals(estado(id))), Duration.ofSeconds(20));
        } finally {
            seguir.set(false);
            cola.join();
        }
        assertThat(fallaDeLaCola.get()).isNull();
        for (long id : ids) {
            String nombre = jdbc.queryForObject("SELECT nombre FROM comprobante_archivo WHERE comprobante_id = ?",
                    String.class, id);
            assertThat(SUNAT.enviosDe(nombre + ".zip")).as("envíos de " + nombre).isEqualTo(1);
        }
    }

    /** Reintentar mientras otro hilo está enviando a SUNAT daría un segundo envío en paralelo. */
    @Test
    void reintentarNoDuplicaUnEnvioEnCurso() throws Exception {
        SUNAT.demorar(Duration.ofSeconds(3));
        long id = comprobanteDe(vender().andExpect(status().isCreated()).andReturn());
        esperar(() -> "ENVIADO".equals(estado(id)), Duration.ofSeconds(5));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> comprobantes.reintentar(id))
                .isInstanceOf(pe.edu.tecsup.grifo.comun.ReglaDeNegocioException.class)
                .hasMessageContaining("se está enviando");
        esperar(() -> "ACEPTADO".equals(estado(id)), Duration.ofSeconds(10));
        String nombre = jdbc.queryForObject("SELECT nombre FROM comprobante_archivo WHERE comprobante_id = ?",
                String.class, id);
        assertThat(SUNAT.enviosDe(nombre + ".zip")).isEqualTo(1);
    }

    private int intentos(long id) {
        return jdbc.queryForObject("SELECT intentos FROM comprobante WHERE id = ?", Integer.class, id);
    }

    /** docs/v2/backend.md 4.25: con SUNAT caído la cola deja de llamarlo, y sin tomar comprobantes no gasta intentos. */
    @Test
    void conElCortacircuitoAbiertoLaColaNoTomaComprobantesNiGastaIntentos() throws Exception {
        // las respuestas se encolan de antemano: un corte y, cuando SUNAT vuelve, dos aceptaciones
        SUNAT.responderTexto(502, "<html>Mantenimiento</html>");
        SUNAT.responderCdr("0", "aceptada", List.of());
        SUNAT.responderCdr("0", "aceptada", List.of());
        long id = comprobanteDe(vender().andExpect(status().isCreated()).andReturn());
        esperar(() -> !enviando() && SUNAT.pedidos().size() == 1 && jdbc.queryForObject(
                "SELECT mensaje_respuesta IS NOT NULL FROM comprobante WHERE id = ?", Boolean.class, id),
                Duration.ofSeconds(10));
        assertThat(estado(id)).isEqualTo("ENVIADO");
        int intentosAntes = intentos(id);

        cortacircuitos.circuitBreaker("sunat").transitionToOpenState();
        jdbc.update("UPDATE comprobante SET proximo_intento = now() - interval '1 second' WHERE id = ?", id);
        assertThat(emisor.procesarCola()).isZero();
        emisor.intentar(id);
        assertThat(intentos(id)).isEqualTo(intentosAntes);
        assertThat(estado(id)).isEqualTo("ENVIADO");
        assertThat(SUNAT.pedidos()).hasSize(1);

        // vender no depende de SUNAT: la venta entra y su comprobante espera en la cola, sin intentos
        long otro = comprobanteDe(vender().andExpect(status().isCreated()).andReturn());
        Thread.sleep(300);
        assertThat(estado(otro)).isEqualTo("PENDIENTE");
        assertThat(intentos(otro)).isZero();
        assertThat(SUNAT.pedidos()).hasSize(1);

        // SUNAT vuelve: el cortacircuito se cierra y la cola se pone al día
        cortacircuitos.circuitBreaker("sunat").reset();
        jdbc.update("UPDATE comprobante SET proximo_intento = now() - interval '1 second' WHERE id IN (?, ?)", id, otro);
        emisor.procesarCola();
        assertThat(estado(id)).isEqualTo("ACEPTADO");
        assertThat(estado(otro)).isEqualTo("ACEPTADO");
    }

    @Test
    void cincoCortesDeSunatAbrenElCortacircuitoYUnRechazoNoCuenta() throws Exception {
        var cb = cortacircuitos.circuitBreaker("sunat");
        // un rechazo (SOAP Fault) es SUNAT respondiendo: no cuenta como caída
        for (int i = 0; i < 6; i++) {
            SUNAT.responderFalla("soap-env:Client.2335", "El documento electrónico ha sido alterado");
        }
        long rechazado = comprobanteDe(vender().andExpect(status().isCreated()).andReturn());
        esperar(() -> !enviando() && jdbc.queryForObject(
                "SELECT mensaje_respuesta IS NOT NULL FROM comprobante WHERE id = ?", Boolean.class, rechazado),
                Duration.ofSeconds(10));
        assertThat(cb.getMetrics().getNumberOfFailedCalls()).isZero();

        SUNAT.reiniciar();
        for (int i = 0; i < 5; i++) {
            SUNAT.responderTexto(502, "<html>Mantenimiento</html>");
        }
        long id = comprobanteDe(vender().andExpect(status().isCreated()).andReturn());
        esperar(() -> !enviando() && jdbc.queryForObject(
                "SELECT mensaje_respuesta IS NOT NULL FROM comprobante WHERE id = ?", Boolean.class, id),
                Duration.ofSeconds(10));
        for (int i = 0; i < 4; i++) {
            jdbc.update("UPDATE comprobante SET proximo_intento = now() - interval '1 second' WHERE id = ?", id);
            emisor.intentar(id);
        }
        assertThat(cb.getState()).isEqualTo(io.github.resilience4j.circuitbreaker.CircuitBreaker.State.OPEN);
        assertThat(jdbc.queryForObject("SELECT mensaje_respuesta FROM comprobante WHERE id = ?", String.class, id))
                .startsWith("Sin respuesta de SUNAT");
    }

    private org.springframework.test.web.servlet.ResultActions vender() throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.boleta().galones(e.manguera, "2").pago("EFECTIVO", "33.00").json()));
    }

    /** Solo las facturas y sus notas se consultan en SUNAT (getStatusCdr). */
    private org.springframework.test.web.servlet.ResultActions venderFactura() throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.factura("20601234565", "Transportes Andinos de Prueba S.A.C.")
                        .galones(e.manguera, "2").pago("EFECTIVO", "33.00").json()));
    }

    private static long comprobanteDe(MvcResult venta) throws Exception {
        return ((Number) JsonPath.read(venta.getResponse().getContentAsString(), "$.comprobante.id")).longValue();
    }

    private String estado(long id) {
        return jdbc.queryForObject("SELECT estado FROM comprobante WHERE id = ?", String.class, id);
    }

    /** Hay un comprobante de esta estación pendiente y sin reclamar: el envío en segundo plano aún no lo tomó. */
    private boolean enviando() {
        return jdbc.queryForObject("SELECT count(*) FROM comprobante k JOIN serie_comprobante s ON s.id = k.serie_id "
                + "WHERE s.estacion_id = ? AND k.estado = 'PENDIENTE'", Long.class, e.estacion) > 0;
    }

    static void esperar(Supplier<Boolean> condicion, Duration maximo) {
        long limite = System.nanoTime() + maximo.toNanos();
        while (!condicion.get()) {
            if (System.nanoTime() > limite) {
                throw new AssertionError("No se cumplió la condición en " + maximo);
            }
            try {
                Thread.sleep(50);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
