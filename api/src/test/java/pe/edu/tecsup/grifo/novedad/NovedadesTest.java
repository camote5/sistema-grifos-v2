package pe.edu.tecsup.grifo.novedad;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.aviso.EventosDeOperacion;
import pe.edu.tecsup.grifo.central.ClienteCentral;
import pe.edu.tecsup.grifo.central.DuenoDelCentro;
import pe.edu.tecsup.grifo.central.LatidoDeCelda;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.estacion.ModoCelda;
import pe.edu.tecsup.grifo.facturacion.EmisorComprobantes;
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.producto.ClientePrecios;
import pe.edu.tecsup.grifo.producto.PrecioProductoRepository;
import pe.edu.tecsup.grifo.producto.ProductoRepository;
import pe.edu.tecsup.grifo.producto.SincronizadorDePrecios;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;
import pe.edu.tecsup.grifo.terminal.EventosDeActivacion;
import pe.edu.tecsup.grifo.terminal.EventosDeIngreso;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.ActivacionPendiente;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.SolicitudResponse;

/**
 * Novedades de la sede (docs/v2/backend.md 4.29), con commits reales: se anotan después del commit de la operación
 * que las origina, en su propia transacción, y nunca la hacen fallar. Usa el prefijo "n" y borra todo al final.
 */
@SpringBootTest
@AutoConfigureMockMvc
class NovedadesTest {

    private static final String PRECIOS = "http://precios.prueba:8082";

    @Autowired
    private MockMvc mvc;
    @MockitoSpyBean
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private ApplicationEventPublisher eventos;
    @Autowired
    private PseSimulado pse;
    @Autowired
    private EmisorComprobantes emisor;
    @Autowired
    private PrecioProductoRepository precios;
    @Autowired
    private ProductoRepository productos;
    @Autowired
    private EstacionRepository estaciones;
    @Autowired
    private PlatformTransactionManager transacciones;
    @Autowired
    private EstacionService servicio;
    @Autowired
    private DuenoDelCentro duenos;
    @MockitoSpyBean
    private Novedades novedades;
    @Value("${spring.datasource.url}")
    private String url;
    @Value("${spring.datasource.username}")
    private String usuario;
    @Value("${spring.datasource.password}")
    private String clave;

    private Escenario e;
    private String admin;
    private String operador;
    private long inicio;
    private long versionDePrecios;

    @BeforeEach
    void preparar() throws Exception {
        inicio = jdbc.queryForObject("SELECT COALESCE(max(id), 0) FROM novedad", Long.class);
        versionDePrecios = jdbc.queryForObject("SELECT version FROM sincronizacion_precios WHERE id = 1", Long.class);
        e = Escenario.preparar(jdbc, passwordEncoder, "n", false);
        admin = Escenario.entrar(mvc, "n.admin");
        operador = Escenario.entrar(mvc, "n.operador");
    }

    @AfterEach
    void limpiar() {
        pse.reiniciar();
        jdbc.update("DELETE FROM novedad WHERE id > ?", inicio);
        jdbc.update("UPDATE sincronizacion_precios SET version = ? WHERE id = 1", versionDePrecios);
        jdbc.update("UPDATE estacion SET bloqueada = false, bloqueo_motivo = NULL, bloqueada_en = NULL, bloqueada_por = NULL"
                + " WHERE id = ?", e.estacion);
        e.limpiar(jdbc);
    }

    // ---------- cajas ----------

    @Test
    void unaCajaCerradaConVeinteDeMenosDejaUnaNovedadConOperadorTurnoYAutor() throws Exception {
        int caja = abrirCaja();
        cerrarCaja(caja, "80.00").andExpect(status().isOk());

        List<Map<String, Object>> filas = nuevas();
        assertThat(filas).hasSize(1);
        Map<String, Object> fila = filas.getFirst();
        assertThat(fila.get("tipo")).isEqualTo("caja_con_faltante");
        assertThat(fila.get("autor")).isEqualTo("n.admin");
        assertThat(fila.get("clave")).isEqualTo("caja_con_faltante:" + caja);
        String datos = (String) fila.get("datos");
        assertThat(JsonPath.<String>read(datos, "$.operador")).isEqualTo("Rosa Quispe");
        assertThat(JsonPath.<String>read(datos, "$.turno")).isEqualTo(jdbc.queryForObject(
                "SELECT t.nombre FROM turno_caja c JOIN turno t ON t.id = c.turno_id WHERE c.id = ?", String.class, caja));
        assertThat(JsonPath.<String>read(datos, "$.diferencia")).isEqualTo("-20.00");
    }

    @Test
    void unaCajaCerradaConUnSolDeDiferenciaNoDejaNovedad() throws Exception {
        cerrarCaja(abrirCaja(), "99.00").andExpect(status().isOk());

        assertThat(nuevas()).isEmpty();
    }

    @Test
    void unaCajaCerradaConSobranteDeDosSolesDejaNovedad() throws Exception {
        cerrarCaja(abrirCaja(), "102.00").andExpect(status().isOk());

        List<Map<String, Object>> filas = nuevas();
        assertThat(filas).hasSize(1);
        assertThat(JsonPath.<String>read((String) filas.getFirst().get("datos"), "$.diferencia")).isEqualTo("2.00");
    }

    @Test
    void abrirOEntregarUnaCajaNoDejaNovedad() throws Exception {
        abrirCaja();
        mvc.perform(post("/api/v1/cajas/actual/entrega").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"efectivoDeclarado\":50.00}"))
                .andExpect(status().isOk());

        assertThat(nuevas()).isEmpty();
    }

    // ---------- comprobantes ----------

    @Test
    void unComprobanteRechazadoDejaUnaSolaNovedadAunqueSeAviseDosVeces() throws Exception {
        long comprobante = venderYEnviar(PseSimulado.Modo.RECHAZAR);
        eventos.publishEvent(new EventosDeOperacion.ComprobanteActualizado(comprobante, null, e.estacion, "RECHAZADO"));

        List<Map<String, Object>> filas = nuevas();
        assertThat(filas).hasSize(1);
        Map<String, Object> fila = filas.getFirst();
        assertThat(fila.get("tipo")).isEqualTo("comprobante_rechazado");
        assertThat(fila.get("autor")).isNull();
        assertThat(fila.get("clave")).isEqualTo("comprobante_rechazado:" + comprobante);
        Map<String, Object> enLaBase = jdbc.queryForMap("SELECT serie, numero, mensaje_respuesta FROM comprobante"
                + " WHERE id = ?", comprobante);
        String datos = (String) fila.get("datos");
        assertThat(JsonPath.<String>read(datos, "$.comprobante"))
                .isEqualTo(enLaBase.get("serie") + "-" + String.format("%08d", (Integer) enLaBase.get("numero")));
        assertThat(JsonPath.<String>read(datos, "$.motivo")).isEqualTo(enLaBase.get("mensaje_respuesta"));

        String otraClave = "comprobante_rechazado:prueba-" + comprobante;
        assertThat(novedades.anotar("comprobante_rechazado", null, otraClave, Map.of("comprobante", "B"))).isTrue();
        assertThat(novedades.anotar("comprobante_rechazado", null, otraClave, Map.of("comprobante", "B"))).isFalse();
    }

    @Test
    void unComprobanteAceptadoNoDejaNovedad() throws Exception {
        venderYEnviar(PseSimulado.Modo.ACEPTAR);

        assertThat(nuevas()).isEmpty();
    }

    // ---------- bloqueos y precios ----------

    @Test
    void bloquearYDesbloquearDejanDosNovedadesConSuAutor() throws Exception {
        String dueno = Escenario.entrar(mvc, "n.dueno");
        bloquear(dueno, "{\"bloquear\":true,\"motivo\":\"Robo\"}");
        bloquear(dueno, "{\"bloquear\":false}");

        List<Map<String, Object>> filas = nuevas();
        assertThat(filas).extracting(f -> f.get("tipo")).containsExactly("estacion_bloqueada", "estacion_desbloqueada");
        assertThat(filas).extracting(f -> f.get("autor")).containsExactly("n.dueno", "n.dueno");
        assertThat(filas).extracting(f -> f.get("clave")).containsOnlyNulls();
        assertThat(JsonPath.<String>read((String) filas.get(0).get("datos"), "$.motivo")).isEqualTo("Robo");
        assertThat((String) filas.get(1).get("datos")).isEqualTo("{}");
    }

    @Test
    void elPrecioDeUnProductoDeTiendaNoDejaNovedad() throws Exception {
        Integer tienda = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad) "
                + "VALUES ('N-AGUA', 'Agua 625 ml', 'TIENDA', 'UND') RETURNING id", Integer.class);
        try {
            mvc.perform(put("/api/v1/productos/" + tienda + "/precio").header("Authorization", "Bearer " + Escenario.entrar(mvc, "n.dueno"))
                    .contentType(MediaType.APPLICATION_JSON).content("{\"precio\":2.5}")).andExpect(status().isOk());

            assertThat(nuevas()).isEmpty();
        } finally {
            jdbc.update("DELETE FROM precio_producto WHERE producto_id = ?", tienda);
            jdbc.update("DELETE FROM producto WHERE id = ?", tienda);
        }
    }

    @Test
    void elPrecioCambiadoEnLaSedeDejaAnteriorNuevoYSuAutor() throws Exception {
        mvc.perform(put("/api/v1/productos/" + e.producto + "/precio").header("Authorization", "Bearer " + Escenario.entrar(mvc, "n.dueno"))
                .contentType(MediaType.APPLICATION_JSON).content("{\"precio\":17.5}")).andExpect(status().isOk());

        List<Map<String, Object>> filas = nuevas();
        assertThat(filas).hasSize(1);
        assertThat(filas.getFirst().get("tipo")).isEqualTo("precio_cambiado");
        assertThat(filas.getFirst().get("autor")).isEqualTo("n.dueno");
        String datos = (String) filas.getFirst().get("datos");
        assertThat(JsonPath.<String>read(datos, "$.combustible")).isEqualTo("Gasohol 90");
        assertThat(JsonPath.<String>read(datos, "$.anterior")).isEqualTo("16.50");
        assertThat(JsonPath.<String>read(datos, "$.nuevo")).isEqualTo("17.50");
        assertThat(JsonPath.<Object>read(datos, "$.origen")).isNull();
    }

    @Test
    void elPrecioDeMsPreciosDejaAnteriorNuevoYOrigenSinAutor() {
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer ms = MockRestServiceServer.bindTo(constructor).build();
        SincronizadorDePrecios sincronizador = new SincronizadorDePrecios(
                new ClientePrecios(constructor, PRECIOS, "clave-de-servicio"), precios, productos, estaciones, jdbc,
                eventos, transacciones);
        long siguiente = versionDePrecios + 1;
        ms.expect(requestTo(PRECIOS + "/api/v1/precios/vigentes?desdeVersion=" + versionDePrecios))
                .andRespond(withSuccess("{\"version\":" + siguiente + ",\"precios\":[" + precioRemoto("17.33", siguiente)
                        + "]}", MediaType.APPLICATION_JSON));
        assertThat(sincronizador.sincronizar()).isEqualTo(1);
        ms.verify();

        List<Map<String, Object>> filas = nuevas();
        assertThat(filas).hasSize(1);
        assertThat(filas.getFirst().get("tipo")).isEqualTo("precio_cambiado");
        assertThat(filas.getFirst().get("autor")).isNull();
        String datos = (String) filas.getFirst().get("datos");
        assertThat(JsonPath.<String>read(datos, "$.combustible")).isEqualTo("Gasohol 90");
        // la estación no tenía precio propio: no hay anterior
        assertThat(JsonPath.<Object>read(datos, "$.anterior")).isNull();
        assertThat(JsonPath.<String>read(datos, "$.nuevo")).isEqualTo("17.33");
        assertThat(JsonPath.<String>read(datos, "$.origen")).isEqualTo("AUTOMATICO");
    }

    // ---------- ingresos ----------

    @Test
    void unEquipoQuePideActivarseDejaNovedadPeroNoSeAnotaParaElCentro() {
        Boolean activa = jdbc.queryForObject("SELECT activa FROM sincronizacion_central WHERE id = 1", Boolean.class);
        jdbc.update("UPDATE sincronizacion_central SET activa = true WHERE id = 1");
        try {
            OffsetDateTime ahora = OffsetDateTime.now();
            eventos.publishEvent(new EventosDeActivacion.Solicitada(
                    new ActivacionPendiente(456789L, "Tablet de la isla 2", ahora, ahora.plusMinutes(30))));

            List<Map<String, Object>> filas = nuevas();
            assertThat(filas).hasSize(1);
            Map<String, Object> activacion = filas.getFirst();
            assertThat(activacion.get("tipo")).isEqualTo("activacion_pendiente");
            assertThat(activacion.get("clave")).isEqualTo("activacion_pendiente:456789");
            assertThat(activacion.get("autor")).isNull();
            String datos = (String) activacion.get("datos");
            assertThat(JsonPath.<String>read(datos, "$.equipo")).isEqualTo("Tablet de la isla 2");
            assertThat(JsonPath.<Integer>read(datos, "$.solicitud")).isEqualTo(456789);
            // la resuelve el administrador de la sede: no viaja al centro
            assertThat(paraElCentro(activacion.get("id"))).isZero();
        } finally {
            jdbc.update("UPDATE sincronizacion_central SET activa = ? WHERE id = 1", activa);
        }
    }

    @Test
    void unIngresoPendienteDejaNovedadPeroNoSeAnotaParaElCentro() {
        Boolean activa = jdbc.queryForObject("SELECT activa FROM sincronizacion_central WHERE id = 1", Boolean.class);
        long eventosAntes = jdbc.queryForObject("SELECT COALESCE(max(id), 0) FROM evento_salida", Long.class);
        jdbc.update("UPDATE sincronizacion_central SET activa = true WHERE id = 1");
        try {
            eventos.publishEvent(new EventosDeIngreso.Solicitado(new SolicitudResponse(987654L, e.operador,
                    "Rosa Quispe", e.terminal, "N-T1", "Playa 1", e.estacion, e.estacionCodigo, "N-I1", null)));
            assertThat(novedades.anotar("estacion_desbloqueada", "n.admin", null, Map.of())).isTrue();

            List<Map<String, Object>> filas = nuevas();
            assertThat(filas).hasSize(2);
            Map<String, Object> ingreso = filas.getFirst();
            assertThat(ingreso.get("tipo")).isEqualTo("ingreso_pendiente");
            assertThat(ingreso.get("clave")).isEqualTo("ingreso_pendiente:987654");
            String datos = (String) ingreso.get("datos");
            assertThat(JsonPath.<String>read(datos, "$.operador")).isEqualTo("Rosa Quispe");
            assertThat(JsonPath.<String>read(datos, "$.terminal")).isEqualTo("N-T1");
            assertThat(JsonPath.<String>read(datos, "$.isla")).isEqualTo("N-I1");

            assertThat(paraElCentro(ingreso.get("id"))).isZero();
            assertThat(paraElCentro(filas.get(1).get("id"))).isEqualTo(1);
        } finally {
            jdbc.update("UPDATE sincronizacion_central SET activa = ? WHERE id = 1", activa);
            jdbc.update("DELETE FROM evento_salida WHERE id > ?", eventosAntes);
        }
    }

    // ---------- garantías ----------

    @Test
    void laNovedadSeLeeDesdeOtraConexionTrasElCommit() throws Exception {
        int caja = abrirCaja();
        cerrarCaja(caja, "70.00").andExpect(status().isOk());

        try (Connection aparte = DriverManager.getConnection(url, usuario, clave);
                PreparedStatement consulta = aparte.prepareStatement(
                        "SELECT datos->>'diferencia' FROM novedad WHERE clave = ?")) {
            consulta.setString(1, "caja_con_faltante:" + caja);
            try (ResultSet fila = consulta.executeQuery()) {
                assertThat(fila.next()).isTrue();
                assertThat(fila.getString(1)).isEqualTo("-30.00");
            }
        }
    }

    @Test
    void siAnotarFallaLaOperacionQueLaOriginoNoFalla() throws Exception {
        doThrow(new IllegalStateException("novedades rotas")).when(novedades).anotar(any(), any(), any(), anyMap());
        int caja = abrirCaja();

        cerrarCaja(caja, "50.00").andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT estado FROM turno_caja WHERE id = ?", String.class, caja))
                .isEqualTo("CERRADO");
        assertThat(nuevas()).isEmpty();
    }

    @Test
    void seBorranLasDeMasDeTreintaDias() {
        jdbc.update("INSERT INTO novedad (tipo, cuando, datos) VALUES ('estacion_desbloqueada', now() - interval '31 days',"
                + " '{}'), ('estacion_desbloqueada', now() - interval '29 days', '{}')");

        novedades.limpiar();

        List<Map<String, Object>> filas = nuevas();
        assertThat(filas).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM novedad WHERE cuando < now() - interval '30 days'",
                Integer.class)).isZero();
    }

    @Test
    void laNovedadAvisaPorSseALosAdministradores() throws Exception {
        MockHttpServletResponse panel = suscribir(admin);

        novedades.anotar("estacion_desbloqueada", "n.admin", null, Map.of());

        long numero = (Long) nuevas().getFirst().get("id");
        // el evento entero, hasta la línea en blanco que lo cierra: el nombre llega antes que los datos
        String evento = "event:novedad\ndata: {\"numero\":" + numero + "}\n\n";
        long limite = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!panel.getContentAsString().contains(evento) && System.nanoTime() < limite) {
            Thread.sleep(50);
        }
        assertThat(panel.getContentAsString()).contains(evento);
    }

    @Test
    void laListaUltimoYTotalSalenDeUnaSolaFotoAunqueOtraNovedadSeConfirmeEnMedio() throws Exception {
        novedades.anotar("estacion_desbloqueada", "n.admin", null, Map.of());
        long primera = (Long) nuevas().getFirst().get("id");
        // justo antes de calcular «ultimo», otra conexión confirma una novedad nueva
        AtomicLong colada = new AtomicLong();
        doAnswer(invocacion -> {
            if (colada.get() == 0) {
                colada.set(insertarDesdeOtraConexion());
            }
            return invocacion.callRealMethod();
        }).when(jdbc).queryForObject(eq("SELECT COALESCE(max(id), 0) FROM novedad"), eq(Long.class));

        String cuerpo = mvc.perform(get("/api/v1/novedades").param("despuesDe", String.valueOf(inicio))
                .header("Authorization", "Bearer " + admin)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(colada.get()).isGreaterThan(primera);
        assertThat(JsonPath.<List<Number>>read(cuerpo, "$.novedades[*].numero")).extracting(Number::longValue)
                .containsExactly(primera);
        // quien guarda «ultimo» no se salta la colada: la recibe en la siguiente consulta
        assertThat(((Number) JsonPath.read(cuerpo, "$.ultimo")).longValue()).isEqualTo(primera);
        assertThat(((Number) JsonPath.read(cuerpo, "$.total")).longValue()).isEqualTo(1);
    }

    @Test
    void mientrasOtroTieneElCandadoAnotarEsperaYAlSoltarloInserta() throws Exception {
        String claveDePrueba = "candado:" + inicio;
        try (var hilos = Executors.newSingleThreadExecutor();
                Connection otra = DriverManager.getConnection(url, usuario, clave)) {
            otra.setAutoCommit(false);
            try (PreparedStatement candado = otra.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                candado.setLong(1, Novedades.CANDADO);
                candado.execute();
            }
            Future<Boolean> anotada = hilos.submit(
                    () -> novedades.anotar("estacion_desbloqueada", "n.admin", claveDePrueba, Map.of()));

            esperarHasta(() -> jdbc.queryForObject("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory'"
                    + " AND NOT granted AND classid::bigint = ? AND objid::bigint = ?"
                    + " AND database = (SELECT oid FROM pg_database WHERE datname = current_database())", Integer.class,
                    Novedades.CANDADO >>> 32, Novedades.CANDADO & 0xFFFFFFFFL) > 0);
            assertThat(anotada).isNotDone();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM novedad WHERE clave = ?", Integer.class, claveDePrueba))
                    .isZero();

            otra.commit();
            assertThat(anotada.get(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM novedad WHERE clave = ?", Integer.class, claveDePrueba))
                .isEqualTo(1);
    }

    @Test
    void unBloqueoOrdenadoDesdeElCentroTieneDeAutorLaCuentaEspejoDelDueno() {
        String delCentro = "propietaria.de.la.red.de.grifos.del.norte";   // 41 caracteres: se corta a 33
        long orden = 987_001L;
        String central = "http://central.prueba:8083";
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer centro = MockRestServiceServer.bindTo(constructor).build();
        String sede = "\"sede\":{\"codigo\":\"" + e.estacionCodigo + "\",\"numeroSerie\":1,\"bloqueada\":false}";
        centro.expect(requestTo(central + "/api/v1/celdas/latido")).andRespond(withSuccess("{\"version\":1," + sede
                + ",\"ordenes\":[{\"id\":" + orden + ",\"tipo\":\"BLOQUEAR\",\"motivo\":\"Fuga\",\"creadaPor\":\""
                + delCentro + "\"}]}", MediaType.APPLICATION_JSON));
        centro.expect(requestTo(central + "/api/v1/celdas/latido"))
                .andRespond(withSuccess("{\"version\":1," + sede + ",\"ordenes\":[]}", MediaType.APPLICATION_JSON));
        LatidoDeCelda latido = new LatidoDeCelda(new ClienteCentral(constructor, central, "clave-de-la-celda",
                e.estacionCodigo), new ModoCelda(e.estacionCodigo, null, null, null, 1), estaciones, servicio, duenos,
                jdbc, "prueba");
        try {
            latido.latir();

            centro.verify();
            List<Map<String, Object>> filas = nuevas();
            assertThat(filas).extracting(f -> f.get("tipo")).containsExactly("estacion_bloqueada");
            assertThat(filas.getFirst().get("autor")).isEqualTo("propietaria.de.la.red.de.grifos.d@centro")
                    .isEqualTo(DuenoDelCentro.nombreLocal(delCentro));
        } finally {
            jdbc.update("UPDATE estacion SET bloqueada = false, bloqueo_motivo = NULL, bloqueada_en = NULL,"
                    + " bloqueada_por = NULL WHERE id = ?", e.estacion);
            jdbc.update("DELETE FROM orden_del_centro WHERE id = ?", orden);
            jdbc.update("DELETE FROM usuario WHERE username = ?", DuenoDelCentro.nombreLocal(delCentro));
        }
    }

    // ---------- ayudas ----------

    /** Confirma una novedad desde una conexión aparte, con autocommit, y devuelve su número. */
    private long insertarDesdeOtraConexion() throws Exception {
        try (Connection aparte = DriverManager.getConnection(url, usuario, clave);
                PreparedStatement insercion = aparte.prepareStatement("INSERT INTO novedad (tipo, cuando, datos)"
                        + " VALUES ('estacion_desbloqueada', now(), '{}') RETURNING id");
                ResultSet fila = insercion.executeQuery()) {
            fila.next();
            return fila.getLong(1);
        }
    }

    /** Espera, hasta 10 s, a que se cumpla la condición. */
    private static void esperarHasta(BooleanSupplier condicion) throws InterruptedException {
        long limite = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!condicion.getAsBoolean()) {
            assertThat(System.nanoTime()).as("la condición no se cumplió en 10 s").isLessThan(limite);
            Thread.sleep(20);
        }
    }

    private List<Map<String, Object>> nuevas() {
        return jdbc.queryForList("SELECT id, tipo, autor, clave, datos::text AS datos FROM novedad WHERE id > ? ORDER BY id",
                inicio);
    }

    private int paraElCentro(Object novedad) {
        return jdbc.queryForObject("SELECT count(*) FROM evento_salida WHERE tabla = 'novedad' AND fila_id = ?",
                Integer.class, novedad);
    }

    private int abrirCaja() throws Exception {
        return JsonPath.read(mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResultActions cerrarCaja(int caja, String contado) throws Exception {
        return mvc.perform(post("/api/v1/cajas/" + caja + "/cierre").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"efectivoContado\":" + contado + "}"));
    }

    private void bloquear(String token, String cuerpo) throws Exception {
        mvc.perform(post("/api/v1/estaciones/" + e.estacion + "/bloqueo").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpo)).andExpect(status().isOk());
    }

    /** Vende sin conexión con el PSE y luego envía el comprobante con el modo pedido. */
    private long venderYEnviar(PseSimulado.Modo modo) throws Exception {
        abrirCaja();
        pse.cambiarModo(PseSimulado.Modo.SIN_CONEXION);
        String venta = mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00").json()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long comprobante = ((Number) JsonPath.read(venta, "$.comprobante.id")).longValue();
        // Sin los datos de la empresa no se emite: se ponen solo si faltan y se quitan al final.
        boolean conEmpresa = jdbc.update("""
                INSERT INTO empresa (id, ruc, razon_social, direccion_fiscal)
                VALUES (1, '20131312955', 'Grifos de Prueba S.A.C.', 'Av. Principal 100, Lima')
                ON CONFLICT (id) DO NOTHING""") == 1;
        try {
            pse.cambiarModo(modo);
            jdbc.update("UPDATE comprobante SET proximo_intento = now() - interval '1 second' WHERE id = ?", comprobante);
            emisor.intentar(comprobante);
        } finally {
            if (conEmpresa) {
                jdbc.update("DELETE FROM empresa WHERE id = 1");
            }
        }
        return comprobante;
    }

    private String precioRemoto(String precio, long version) {
        return "{\"sede\":\"" + e.estacionCodigo + "\",\"producto\":\"N-G90\",\"precio\":" + precio + ",\"version\":"
                + version + ",\"vigenteDesde\":\"2026-11-25T00:00:00-05:00\",\"origen\":\"AUTOMATICO\"}";
    }

    private MockHttpServletResponse suscribir(String token) throws Exception {
        String ticket = JsonPath.read(mvc.perform(post("/api/v1/auth/eventos/ticket")
                .header("Authorization", "Bearer " + token)).andReturn().getResponse().getContentAsString(), "$.ticket");
        return mvc.perform(get("/api/v1/eventos").param("ticket", ticket)).andExpect(request().asyncStarted())
                .andReturn().getResponse();
    }
}
