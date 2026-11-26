package pe.edu.tecsup.grifo.producto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.prueba.Catalogo;
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * El sincronizador empareja los precios de ms-precios por la CLAVE del catálogo de combustibles (y, por compatibilidad
 * con un ms-precios anterior, por el código). Al habilitar un combustible con ms-precios activo, la API pide en el
 * acto la reconciliación, ya confirmada la transacción, y un fallo de ms-precios nunca impide habilitar.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
// el ClientePrecios simulado crea un contexto de pruebas más (cada uno con su pozo): con un pozo pequeño no agota
// las 100 conexiones de la base de pruebas (sin esto falla FirmaConLlaveConfiguradaTest con «too many clients»)
@TestPropertySource(properties = "spring.datasource.hikari.maximum-pool-size=4")
@org.junit.jupiter.api.extension.ExtendWith(OutputCaptureExtension.class)
class SincronizadorPorClaveTest {

    static final String URL = "http://precios.prueba:8082";
    static final String VIGENTES = URL + "/api/v1/precios/vigentes?desdeVersion=";

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired PrecioProductoRepository precios;
    @Autowired ProductoRepository productos;
    @Autowired EstacionRepository estaciones;
    @Autowired ApplicationEventPublisher eventos;
    @Autowired PlatformTransactionManager tx;
    /** El ms-precios que ve la API real (ProductoService y su sincronizador); los demás casos arman su propio cliente. */
    @MockitoBean ClientePrecios clienteDeLaApi;

    Escenario e;
    MockRestServiceServer ms;
    SincronizadorDePrecios sincronizador;

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder);
        if (TestTransaction.isActive()) {
            Catalogo.liberar(jdbc);
        }
        RestClient.Builder constructor = RestClient.builder();
        ms = MockRestServiceServer.bindTo(constructor).build();
        sincronizador = new SincronizadorDePrecios(new ClientePrecios(constructor, URL, "clave-de-servicio"), precios,
                productos, estaciones, jdbc, eventos, tx);
    }

    /** Las pruebas sin transacción dejaron datos confirmados: se borran los del escenario. */
    @AfterEach
    void limpiar() {
        if (!TestTransaction.isActive()) {
            e.limpiar(jdbc);
        }
    }

    private String respuesta(long version, String... precios) {
        return "{\"version\":" + version + ",\"precios\":[" + String.join(",", precios) + "]}";
    }

    private String precio(String sede, String producto, String precio, long version) {
        return "{\"sede\":\"" + sede + "\",\"producto\":\"" + producto + "\",\"precio\":" + precio + ",\"version\":"
                + version + ",\"vigenteDesde\":\"2026-11-25T00:00:00-05:00\",\"origen\":\"AUTOMATICO\"}";
    }

    private int combustible(String codigo, String nombre, String clave) {
        return jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad, combustible_clave)"
                + " VALUES (?, ?, 'COMBUSTIBLE', 'GAL', ?) RETURNING id", Integer.class, codigo, nombre, clave);
    }

    private BigDecimal vigenteDeLaEstacion(int producto) {
        return precios.findByProductoIdAndEstacionIdAndVigenteHastaIsNull(producto, e.estacion)
                .map(PrecioProducto::getPrecio).orElse(null);
    }

    private void msEntrega(String respuesta) {
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta, MediaType.APPLICATION_JSON));
    }

    @Test
    void aplica_un_precio_que_llega_por_clave() {
        int gasohol = combustible("002", "Gasohol Regular", "GASOHOL_REGULAR");
        msEntrega(respuesta(1, precio(e.estacionCodigo, "GASOHOL_REGULAR", "17.33", 1)));

        assertThat(sincronizador.sincronizar()).isEqualTo(1);

        assertThat(vigenteDeLaEstacion(gasohol)).isEqualByComparingTo("17.33");
    }

    @Test
    void sigue_aceptando_el_codigo_de_un_ms_precios_anterior() {
        int gasohol = combustible("002", "Gasohol Regular", "GASOHOL_REGULAR");
        msEntrega(respuesta(1, precio(e.estacionCodigo, "002", "17.33", 1)));

        assertThat(sincronizador.sincronizar()).isEqualTo(1);

        assertThat(vigenteDeLaEstacion(gasohol)).isEqualByComparingTo("17.33");
    }

    @Test
    void la_clave_gana_aunque_el_codigo_sea_otro() {
        int diesel = combustible("ZZ-9", "Diésel B5 S50", "DIESEL_B5_S50");
        msEntrega(respuesta(1, precio(e.estacionCodigo, "DIESEL_B5_S50", "15.10", 1)));

        assertThat(sincronizador.sincronizar()).isEqualTo(1);

        assertThat(vigenteDeLaEstacion(diesel)).isEqualByComparingTo("15.10");
    }

    @Test
    void una_clave_no_habilitada_se_ignora_sin_aviso(CapturedOutput salida) {
        msEntrega(respuesta(1, precio(e.estacionCodigo, "GASOLINA_PREMIUM", "21.80", 1)));

        assertThat(sincronizador.sincronizar()).isZero();

        assertThat(salida.getAll().lines().filter(l -> l.contains("WARN") && l.contains("GASOLINA_PREMIUM")))
                .isEmpty();
    }

    @Test
    void una_sede_desconocida_sigue_avisando(CapturedOutput salida) {
        combustible("002", "Gasohol Regular", "GASOHOL_REGULAR");
        msEntrega(respuesta(1, precio("SEDE-INEXISTENTE", "GASOHOL_REGULAR", "17.33", 1)));

        assertThat(sincronizador.sincronizar()).isZero();

        assertThat(salida.getAll().lines().filter(l -> l.contains("WARN") && l.contains("SEDE-INEXISTENTE")))
                .isNotEmpty();
    }

    @Test
    void un_precio_no_cae_en_un_combustible_sin_clave_por_tener_el_mismo_nombre() {
        int sinClave = combustible("G90", "Gasohol 90", null);
        msEntrega(respuesta(1, precio(e.estacionCodigo, "GASOHOL_REGULAR", "17.33", 1)));

        assertThat(sincronizador.sincronizar()).isZero();

        assertThat(vigenteDeLaEstacion(sinClave)).isNull();
    }

    private int tienda(String codigo, String nombre) {
        return jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad)"
                + " VALUES (?, ?, 'TIENDA', 'UND') RETURNING id", Integer.class, codigo, nombre);
    }

    @Test
    void un_precio_de_GLP_no_cae_en_un_producto_de_tienda_con_ese_codigo(CapturedOutput salida) {
        int tienda = tienda("GLP", "Balon de gas");
        msEntrega(respuesta(1, precio(e.estacionCodigo, "GLP", "7.72", 1)));

        assertThat(sincronizador.sincronizar()).isZero();

        assertThat(vigenteDeLaEstacion(tienda)).isNull();
        assertThat(salida.getAll().lines().filter(l -> l.contains("WARN") && l.contains("GLP"))).isEmpty();
    }

    @Test
    void un_precio_de_GNV_no_cae_en_un_combustible_sin_clave_con_ese_codigo() {
        int antiguo = combustible("GNV", "GNV antiguo", null);
        msEntrega(respuesta(1, precio(e.estacionCodigo, "GNV", "2.10", 1)));

        assertThat(sincronizador.sincronizar()).isZero();

        assertThat(vigenteDeLaEstacion(antiguo)).isNull();
    }

    @Test
    void el_respaldo_por_codigo_no_aplica_a_un_producto_de_tienda() {
        int tienda = tienda("002", "Agua");
        msEntrega(respuesta(1, precio(e.estacionCodigo, "002", "3.00", 1)));

        assertThat(sincronizador.sincronizar()).isZero();

        assertThat(vigenteDeLaEstacion(tienda)).isNull();
    }

    // ---------- al habilitar con ms-precios activo ----------

    private String habilitarGasolinaPremium(String precioDelCuerpo, int estadoEsperado) throws Exception {
        String admin = Escenario.entrar(mvc, "v.admin");
        return mvc.perform(post("/api/v1/productos").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"tipo\":\"COMBUSTIBLE\",\"combustible\":\"GASOLINA_PREMIUM\",\"precio\":"
                                + precioDelCuerpo + "}"))
                .andExpect(status().is(estadoEsperado)).andReturn().getResponse().getContentAsString();
    }

    private int idDeGasolinaPremium() {
        return jdbc.queryForObject("SELECT id FROM producto WHERE combustible_clave = 'GASOLINA_PREMIUM'",
                Integer.class);
    }

    @Test
    void con_ms_precios_activo_el_precio_del_cuerpo_se_ignora() throws Exception {
        when(clienteDeLaApi.activo()).thenReturn(true);

        habilitarGasolinaPremium("99.99", 201);

        // dentro de la transacción de la prueba no hay commit: no corre la reconciliación, solo se prueba lo del cuerpo
        assertThat(jdbc.queryForObject("SELECT count(*) FROM precio_producto WHERE producto_id = ?", Integer.class,
                idDeGasolinaPremium())).isZero();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void al_habilitar_un_combustible_llega_su_precio_al_instante() throws Exception {
        Map<Integer, Map<String, Object>> antes = fotoDeLosProductos();
        long versionAntes = jdbc.queryForObject("SELECT version FROM sincronizacion_precios WHERE id = 1", Long.class);
        try {
            Catalogo.liberar(jdbc);
            when(clienteDeLaApi.activo()).thenReturn(true);
            when(clienteDeLaApi.vigentes(anyLong())).thenReturn(new ClientePrecios.RespuestaPrecios(1, List.of(
                    new ClientePrecios.PrecioRemoto(e.estacionCodigo, "GASOLINA_PREMIUM", new BigDecimal("16.50"),
                            1, null, "AUTOMATICO"))));

            habilitarGasolinaPremium("99.99", 201);

            int id = idDeGasolinaPremium();
            // la reconciliación corre en segundo plano: se espera su resultado, no un tiempo fijo
            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10))
                    .untilAsserted(() -> assertThat(vigenteDeLaEstacion(id)).isEqualByComparingTo("16.50"));
            assertThat(jdbc.queryForObject("SELECT count(*) FROM precio_producto WHERE producto_id = ?"
                    + " AND estacion_id IS NULL", Integer.class, id)).isZero();
        } finally {
            restaurar(antes, versionAntes);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void si_ms_precios_falla_el_combustible_se_habilita_igual(CapturedOutput salida) throws Exception {
        Map<Integer, Map<String, Object>> antes = fotoDeLosProductos();
        long versionAntes = jdbc.queryForObject("SELECT version FROM sincronizacion_precios WHERE id = 1", Long.class);
        try {
            Catalogo.liberar(jdbc);
            when(clienteDeLaApi.activo()).thenReturn(true);
            when(clienteDeLaApi.vigentes(anyLong())).thenThrow(new RestClientException("ms-precios caído"));

            habilitarGasolinaPremium("99.99", 201);

            assertThat(jdbc.queryForObject("SELECT count(*) FROM producto WHERE combustible_clave = 'GASOLINA_PREMIUM'",
                    Integer.class)).isEqualTo(1);
            // el intento en segundo plano ocurre y su fallo no se propaga
            org.mockito.Mockito.verify(clienteDeLaApi, org.mockito.Mockito.timeout(10_000)).vigentes(anyLong());
        } finally {
            restaurar(antes, versionAntes);
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void al_enlazar_un_combustible_antiguo_llega_su_precio_al_instante() throws Exception {
        Map<Integer, Map<String, Object>> antes = fotoDeLosProductos();
        long versionAntes = jdbc.queryForObject("SELECT version FROM sincronizacion_precios WHERE id = 1", Long.class);
        try {
            Catalogo.liberar(jdbc);
            int antiguo = combustible("ANT-1", "Premium antigua", null);
            jdbc.update("UPDATE producto SET unidad = (SELECT unidad FROM combustible WHERE clave = 'GASOLINA_PREMIUM')"
                    + " WHERE id = ?", antiguo);
            when(clienteDeLaApi.activo()).thenReturn(true);
            when(clienteDeLaApi.vigentes(anyLong())).thenReturn(new ClientePrecios.RespuestaPrecios(1, List.of(
                    new ClientePrecios.PrecioRemoto(e.estacionCodigo, "GASOLINA_PREMIUM", new BigDecimal("16.50"),
                            1, null, "AUTOMATICO"))));
            String unidad = jdbc.queryForObject("SELECT unidad FROM producto WHERE id = ?", String.class, antiguo);

            String admin = Escenario.entrar(mvc, "v.admin");
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/productos/"
                            + antiguo).header("Authorization", "Bearer " + admin)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"combustible\":\"GASOLINA_PREMIUM\",\"nombre\":\"Premium antigua\","
                                    + "\"unidad\":\"" + unidad + "\",\"activo\":true}"))
                    .andExpect(status().isOk());

            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10))
                    .untilAsserted(() -> assertThat(vigenteDeLaEstacion(antiguo)).isEqualByComparingTo("16.50"));
        } finally {
            restaurar(antes, versionAntes);
        }
    }

    /** Una prueba sin transacción confirma: se guarda la foto de los productos para dejarlos como estaban. */
    private Map<Integer, Map<String, Object>> fotoDeLosProductos() {
        Map<Integer, Map<String, Object>> foto = new java.util.HashMap<>();
        jdbc.queryForList("SELECT id, codigo, combustible_clave, letra_ramal FROM producto")
                .forEach(f -> foto.put((Integer) f.get("id"), f));
        return foto;
    }

    private void restaurar(Map<Integer, Map<String, Object>> antes, long version) {
        for (Integer id : jdbc.queryForList("SELECT id FROM producto", Integer.class)) {
            if (!antes.containsKey(id)) {
                jdbc.update("DELETE FROM precio_producto WHERE producto_id = ?", id);
                jdbc.update("DELETE FROM historial_configuracion WHERE entidad = 'PRODUCTO' AND entidad_id = ?", id);
                jdbc.update("DELETE FROM producto WHERE id = ?", id);
            }
        }
        jdbc.update("UPDATE producto SET combustible_clave = NULL, letra_ramal = NULL");
        antes.forEach((id, f) -> jdbc.update("UPDATE producto SET codigo = ?, combustible_clave = ?, letra_ramal = ?"
                + " WHERE id = ?", f.get("codigo"), f.get("combustible_clave"), f.get("letra_ramal"), id));
        jdbc.update("UPDATE sincronizacion_precios SET version = ? WHERE id = 1", version);
    }
}
