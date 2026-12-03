package pe.edu.tecsup.grifo.aviso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.tecsup.grifo.facturacion.EmisorComprobantes;
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Avisos en vivo de la operación (v2, docs/v2/backend.md 4.2), con transacciones reales: el aviso
 * sale solo después del commit. Criterios:
 * 1. Una venta nueva llega al administrador como "venta" (con su total y medio); una terminal no la recibe.
 * 2. El comprobante actualizado llega al administrador como "comprobante".
 * 3. La caja llega al administrador y a su propio operador; no a otro operador ni a otra estación.
 * 4. El precio llega a todos; el bloqueo, al administrador y a las terminales de esa estación.
 * 5. Si la transacción se deshace, no llega ningún aviso.
 *
 * Usa los prefijos "e" (estación propia) y "f" (otra estación) y borra todo al final.
 */
@SpringBootTest
@AutoConfigureMockMvc
class AvisosDeOperacionTest {

    private static final Duration ESPERA = Duration.ofSeconds(5);
    private static final long SILENCIO_MS = 1500;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PlatformTransactionManager transacciones;
    @Autowired
    private ApplicationEventPublisher eventos;
    @Autowired
    private AvisosEnVivo avisos;

    private Escenario e;
    private Escenario otra;
    private String admin;
    private String operador;
    private String companero;
    private String operadorOtra;
    @Autowired
    private PseSimulado pse;
    @Autowired
    private EmisorComprobantes emisor;

    private SseEmitter roto;
    private SseEmitter lento;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder, "e", false);
        otra = Escenario.preparar(jdbc, passwordEncoder, "f", false);
        admin = Escenario.entrar(mvc, "e.admin");
        operador = Escenario.entrar(mvc, "e.operador");
        companero = Escenario.entrar(mvc, "e.operador2");
        operadorOtra = Escenario.entrar(mvc, "f.operador");
    }

    @AfterEach
    void limpiar() {
        pse.reiniciar();
        if (roto != null) {
            avisos.quitarAdministrador(roto);
        }
        if (lento != null) {
            avisos.quitarAdministrador(lento);
        }
        jdbc.update("UPDATE estacion SET bloqueada = false, bloqueo_motivo = NULL, bloqueada_en = NULL, bloqueada_por = NULL "
                + "WHERE id IN (?, ?)", e.estacion, otra.estacion);
        otra.limpiar(jdbc);
        e.limpiar(jdbc);
    }

    // ---------- 1 y 2. ventas y comprobantes ----------

    @Test
    void laVentaNuevaLlegaAlAdministradorConSuTotalYSuMedio() throws Exception {
        abrirCaja(operador);
        MockHttpServletResponse panel = suscribir(admin);
        MockHttpServletResponse terminal = suscribir(operador);
        MockHttpServletResponse ajena = suscribir(operadorOtra);

        String venta = vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"))
                .andReturn().getResponse().getContentAsString();
        int ventaId = JsonPath.read(venta, "$.id");

        String dato = esperar(panel, "venta");
        assertThat(JsonPath.<Integer>read(dato, "$.ventaId")).isEqualTo(ventaId);
        assertThat(JsonPath.<Number>read(dato, "$.total").doubleValue()).isEqualTo(165.00);
        assertThat(JsonPath.<String>read(dato, "$.medio")).isEqualTo("EFECTIVO");
        assertThat(JsonPath.<Integer>read(dato, "$.estacionId")).isEqualTo((int) e.estacion);
        assertThat(JsonPath.<Integer>read(dato, "$.islaId")).isEqualTo(e.isla);
        assertThat(JsonPath.<Integer>read(dato, "$.cajaId")).isNotNull();
        callar(terminal, "event:venta");
        callar(ajena, "event:venta");
    }

    @Test
    void elDuenoTambienRecibeLosAvisosComoAdministrador() throws Exception {
        abrirCaja(operador);
        String dueno = Escenario.entrar(mvc, "e.dueno");
        MockHttpServletResponse panel = suscribir(dueno);
        esperar(panel, "pendientes");

        vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00")).andExpect(status().isCreated());

        assertThat(JsonPath.<String>read(esperar(panel, "venta"), "$.medio")).isEqualTo("EFECTIVO");
    }

    @Test
    void conVariosMediosElMedioEsMixto() throws Exception {
        abrirCaja(operador);
        MockHttpServletResponse panel = suscribir(admin);

        vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "65.00").pago("TARJETA", "100.00"))
                .andExpect(status().isCreated());

        assertThat(JsonPath.<String>read(esperar(panel, "venta"), "$.medio")).isEqualTo("MIXTO");
    }

    @Test
    void unaVentaRepetidaNoAvisaDeNuevo() throws Exception {
        abrirCaja(operador);
        MockHttpServletResponse panel = suscribir(admin);
        VentaJson venta = VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00");

        vender(venta).andExpect(status().isCreated());
        esperar(panel, "venta");
        vender(venta).andExpect(status().isOk());

        Thread.sleep(SILENCIO_MS);
        assertThat(cuantos(panel.getContentAsString(), "event:venta")).isEqualTo(1);
    }

    @Test
    void elComprobanteActualizadoLlegaAlAdministrador() throws Exception {
        abrirCaja(operador);
        MockHttpServletResponse panel = suscribir(admin);
        MockHttpServletResponse terminal = suscribir(operador);

        String venta = vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"))
                .andReturn().getResponse().getContentAsString();

        String dato = esperar(panel, "comprobante");
        assertThat(JsonPath.<Integer>read(dato, "$.ventaId")).isEqualTo(JsonPath.<Integer>read(venta, "$.id"));
        assertThat(JsonPath.<Integer>read(dato, "$.comprobanteId")).isNotNull();
        assertThat(JsonPath.<Integer>read(dato, "$.estacionId")).isEqualTo((int) e.estacion);
        assertThat(JsonPath.<String>read(dato, "$.estado")).isNotBlank();
        callar(terminal, "event:comprobante");
    }

    /**
     * Un reintento que deja el comprobante en el mismo estado (error temporal: sigue ENVIADO) no avisa;
     * el primer intento (PENDIENTE a ENVIADO) y la aceptación sí.
     */
    @Test
    void elComprobanteSoloAvisaCuandoCambiaSuEstado() throws Exception {
        abrirCaja(operador);
        MockHttpServletResponse panel = suscribir(admin);
        pse.cambiarModo(PseSimulado.Modo.SIN_CONEXION);

        String venta = vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long comprobante = ((Number) JsonPath.read(venta, "$.comprobante.id")).longValue();
        assertThat(JsonPath.<String>read(esperar(panel, "comprobante"), "$.estado")).isEqualTo("ENVIADO");

        // Otro intento sin conexión: sigue ENVIADO, no hay aviso nuevo.
        jdbc.update("UPDATE comprobante SET proximo_intento = now() - interval '1 second' WHERE id = ?", comprobante);
        emisor.intentar(comprobante);
        assertThat(jdbc.queryForObject("SELECT intentos FROM comprobante WHERE id = ?", Integer.class, comprobante))
                .isEqualTo(2);
        Thread.sleep(SILENCIO_MS);
        assertThat(cuantos(panel.getContentAsString(), "event:comprobante")).isEqualTo(1);

        // Vuelve la conexión: lo acepta y avisa. Sin los datos de la empresa no se emite: se ponen solo si
        // faltan, y se quitan al final para no pisar los de la base.
        boolean conEmpresa = jdbc.update("""
                INSERT INTO empresa (id, ruc, razon_social, direccion_fiscal)
                VALUES (1, '20131312955', 'Grifos de Prueba S.A.C.', 'Av. Principal 100, Lima')
                ON CONFLICT (id) DO NOTHING""") == 1;
        try {
            pse.cambiarModo(PseSimulado.Modo.ACEPTAR);
            jdbc.update("UPDATE comprobante SET proximo_intento = now() - interval '1 second' WHERE id = ?",
                    comprobante);
            emisor.intentar(comprobante);
        } finally {
            if (conEmpresa) {
                jdbc.update("DELETE FROM empresa WHERE id = 1");
            }
        }
        List<String> datos = datosDe(panel, "comprobante", 2);
        assertThat(datos).hasSize(2);
        assertThat(JsonPath.<String>read(datos.get(1), "$.estado")).isEqualTo("ACEPTADO");
    }

    // ---------- 3. cajas ----------

    @Test
    void laCajaLlegaAlAdministradorYSoloAlOperadorDeEsaCaja() throws Exception {
        MockHttpServletResponse panel = suscribir(admin);
        MockHttpServletResponse propia = suscribir(operador);
        MockHttpServletResponse delCompanero = suscribir(companero);
        MockHttpServletResponse ajena = suscribir(operadorOtra);

        int caja = JsonPath.read(abrirCaja(operador), "$.id");

        for (MockHttpServletResponse quien : List.of(panel, propia)) {
            String dato = esperar(quien, "caja");
            assertThat(JsonPath.<Integer>read(dato, "$.cajaId")).isEqualTo(caja);
            assertThat(JsonPath.<String>read(dato, "$.estado")).isEqualTo("ABIERTO");
            assertThat(JsonPath.<Integer>read(dato, "$.operadorId")).isEqualTo(e.operador);
            assertThat(JsonPath.<Integer>read(dato, "$.estacionId")).isEqualTo((int) e.estacion);
        }
        callar(delCompanero, "event:caja");
        callar(ajena, "event:caja");
    }

    @Test
    void laEntregaYElCierreTambienAvisan() throws Exception {
        int caja = JsonPath.read(abrirCaja(operador), "$.id");
        MockHttpServletResponse panel = suscribir(admin);
        MockHttpServletResponse propia = suscribir(operador);

        mvc.perform(post("/api/v1/cajas/actual/entrega").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"efectivoDeclarado\":100.00}"))
                .andExpect(status().isOk());
        assertThat(JsonPath.<String>read(esperar(panel, "caja"), "$.estado")).isEqualTo("ENTREGADO");
        assertThat(JsonPath.<String>read(esperar(propia, "caja"), "$.estado")).isEqualTo("ENTREGADO");

        mvc.perform(post("/api/v1/cajas/" + caja + "/cierre").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"efectivoContado\":100.00}"))
                .andExpect(status().isOk());
        assertThat(esperarTodos(panel, "caja")).contains("CERRADO");
        assertThat(esperarTodos(propia, "caja")).contains("CERRADO");
    }

    // ---------- 4. precios y bloqueos ----------

    @Test
    void elPrecioLlegaATodos() throws Exception {
        MockHttpServletResponse panel = suscribir(admin);
        MockHttpServletResponse terminal = suscribir(operador);
        MockHttpServletResponse ajena = suscribir(operadorOtra);

        // el precio lo cambia el dueño: el administrador ya no puede
        mvc.perform(put("/api/v1/productos/" + e.producto + "/precio").header("Authorization", "Bearer " + Escenario.entrar(mvc, "e.dueno"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"precio\":17.25}")).andExpect(status().isOk());

        for (MockHttpServletResponse quien : List.of(panel, terminal, ajena)) {
            String dato = esperar(quien, "precio");
            assertThat(JsonPath.<Integer>read(dato, "$.productoId")).isEqualTo(e.producto);
            assertThat(new BigDecimal(JsonPath.<Number>read(dato, "$.precio").toString()))
                    .isEqualByComparingTo("17.25");
        }
    }

    @Test
    void el_aviso_en_vivo_llega_solo_a_las_terminales_de_esa_estacion() throws Exception {
        MockHttpServletResponse panel = suscribir(admin);
        MockHttpServletResponse terminal = suscribir(operador);
        MockHttpServletResponse ajena = suscribir(operadorOtra);

        eventos.publishEvent(new EventosDeOperacion.PrecioCambiado(e.producto, new BigDecimal("18.40"), e.estacion));

        for (MockHttpServletResponse quien : List.of(panel, terminal)) {
            String dato = esperar(quien, "precio");
            assertThat(JsonPath.<Integer>read(dato, "$.productoId")).isEqualTo(e.producto);
            assertThat(JsonPath.<Integer>read(dato, "$.estacionId")).isEqualTo((int) e.estacion);
            assertThat(new BigDecimal(JsonPath.<Number>read(dato, "$.precio").toString()))
                    .isEqualByComparingTo("18.40");
        }
        callar(ajena, "event:precio");
    }

    @Test
    void elBloqueoLlegaAlAdministradorYALasTerminalesDeEsaEstacion() throws Exception {
        MockHttpServletResponse panel = suscribir(admin);
        MockHttpServletResponse terminal = suscribir(operador);
        MockHttpServletResponse ajena = suscribir(operadorOtra);

        // la bloquea el dueño: el administrador ya no puede
        mvc.perform(post("/api/v1/estaciones/" + e.estacion + "/bloqueo").header("Authorization", "Bearer " + Escenario.entrar(mvc, "e.dueno"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"bloquear\":true,\"motivo\":\"Robo\"}"))
                .andExpect(status().isOk());

        for (MockHttpServletResponse quien : List.of(panel, terminal)) {
            String dato = esperar(quien, "bloqueo");
            assertThat(JsonPath.<Integer>read(dato, "$.estacionId")).isEqualTo((int) e.estacion);
            assertThat(JsonPath.<Boolean>read(dato, "$.bloqueada")).isTrue();
            assertThat(JsonPath.<String>read(dato, "$.motivo")).isEqualTo("Robo");
        }
        callar(ajena, "event:bloqueo");
    }

    // ---------- 5. nada si la transacción se deshace ----------

    @Test
    void siLaVentaFallaDentroDeLaTransaccionNoLlegaNingunAviso() throws Exception {
        abrirCaja(operador);
        MockHttpServletResponse panel = suscribir(admin);

        // Crédito sin cliente: la regla falla y la transacción se deshace.
        vender(VentaJson.boleta().galones(e.manguera, "10").pago("CREDITO", "165.00"))
                .andExpect(status().isUnprocessableContent());

        callar(panel, "event:venta");
        callar(panel, "event:comprobante");
    }

    @Test
    void unAvisoPublicadoEnUnaTransaccionQueSeRevierteNoSale() throws Exception {
        MockHttpServletResponse panel = suscribir(admin);
        TransactionTemplate tx = new TransactionTemplate(transacciones);

        try {
            tx.executeWithoutResult(estado -> {
                eventos.publishEvent(new EventosDeOperacion.VentaRegistrada(1L, e.estacion, e.isla, 1,
                        new BigDecimal("10.00"), "EFECTIVO"));
                eventos.publishEvent(new EventosDeOperacion.PrecioCambiado(e.producto, new BigDecimal("1.00"), null));
                throw new IllegalStateException("se deshace");
            });
        } catch (IllegalStateException esperado) {
            // es lo que se quiere
        }

        callar(panel, "event:venta");
        callar(panel, "event:precio");
    }

    // ---------- 6. un suscriptor roto o lento no afecta la operación ----------

    @Test
    void unSuscriptorQueFallaNoRompeLaVentaNiQuitaElAvisoALosDemas() throws Exception {
        abrirCaja(operador);
        roto = new SseEmitter() {
            @Override
            public void send(SseEventBuilder evento) {
                throw new IllegalArgumentException("conexión rota");
            }
        };
        avisos.suscribirAdministrador(roto);
        MockHttpServletResponse panel = suscribir(admin);

        vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"))
                .andExpect(status().isCreated());

        assertThat(esperar(panel, "venta")).contains("\"total\"");
    }

    @Test
    void unSuscriptorLentoNoDemoraLaVentaNiLosDemasAvisos() throws Exception {
        abrirCaja(operador);
        lento = new SseEmitter() {
            @Override
            public void send(SseEventBuilder evento) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException interrumpido) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        avisos.suscribirAdministrador(lento);
        MockHttpServletResponse panel = suscribir(admin);

        long inicio = System.nanoTime();
        vender(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00"))
                .andExpect(status().isCreated());
        long ms = Duration.ofNanos(System.nanoTime() - inicio).toMillis();

        assertThat(ms).as("la venta no espera al suscriptor lento").isLessThan(1500);
        assertThat(esperar(panel, "venta")).contains("\"total\"");
    }

    // ---------- ayudas ----------

    private String abrirCaja(String token) throws Exception {
        return mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
    }

    private ResultActions vender(VentaJson venta) throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content(venta.json()));
    }

    /** Abre la conexión SSE y devuelve la respuesta, que se va llenando con cada evento. */
    private MockHttpServletResponse suscribir(String token) throws Exception {
        String ticket = JsonPath.read(mvc.perform(post("/api/v1/auth/eventos/ticket")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getContentAsString(), "$.ticket");
        return mvc.perform(get("/api/v1/eventos").param("ticket", ticket)).andExpect(request().asyncStarted())
                .andReturn().getResponse();
    }

    /** Espera (con tope) a que llegue el evento y devuelve los datos del primero. */
    private String esperar(MockHttpServletResponse respuesta, String evento) throws Exception {
        List<String> datos = datosDe(respuesta, evento, 1);
        assertThat(datos).as("evento " + evento + " en " + respuesta.getContentAsString()).isNotEmpty();
        return datos.getFirst();
    }

    /** Todos los datos de ese evento tras esperar a que llegue al menos uno más que antes; para cierres. */
    private String esperarTodos(MockHttpServletResponse respuesta, String evento) throws Exception {
        long limite = System.nanoTime() + ESPERA.toNanos();
        while (System.nanoTime() < limite) {
            String contenido = respuesta.getContentAsString();
            if (cuantos(contenido, "event:" + evento) >= 2) {
                return contenido;
            }
            Thread.sleep(50);
        }
        return respuesta.getContentAsString();
    }

    private List<String> datosDe(MockHttpServletResponse respuesta, String evento, int minimo) throws Exception {
        long limite = System.nanoTime() + ESPERA.toNanos();
        List<String> datos = new ArrayList<>();
        while (System.nanoTime() < limite) {
            datos = extraer(respuesta.getContentAsString(), evento);
            if (datos.size() >= minimo) {
                return datos;
            }
            Thread.sleep(50);
        }
        return datos;
    }

    private static List<String> extraer(String contenido, String evento) {
        List<String> datos = new ArrayList<>();
        String[] lineas = contenido.split("\n", -1);
        // Con envío asíncrono la respuesta puede leerse a medio escribir: solo cuenta el evento con su dato y
        // la línea en blanco que lo cierra.
        for (int i = 0; i < lineas.length - 2; i++) {
            if (lineas[i].equals("event:" + evento) && lineas[i + 1].length() > "data:".length()
                    && lineas[i + 1].startsWith("data:")) {
                datos.add(lineas[i + 1].substring("data:".length()));
            }
        }
        return datos;
    }

    /** Verifica que en un lapso corto no llegue ese evento. */
    private void callar(MockHttpServletResponse respuesta, String marca) throws Exception {
        Thread.sleep(SILENCIO_MS);
        assertThat(respuesta.getContentAsString()).doesNotContain(marca);
    }

    private static int cuantos(String contenido, String marca) {
        return contenido.split(java.util.regex.Pattern.quote(marca), -1).length - 1;
    }
}
