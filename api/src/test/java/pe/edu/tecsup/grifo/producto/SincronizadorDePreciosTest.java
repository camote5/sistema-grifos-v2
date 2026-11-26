package pe.edu.tecsup.grifo.producto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.aviso.EventosDeOperacion;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * El sincronizador copia los precios de ms-precios a la API. Sin internet ni ms-precios: un servidor HTTP falso. La
 * API nunca llama a ms-precios al vender ni cotizar; si no responde, el sincronizador no lanza y se sigue vendiendo.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@RecordApplicationEvents
@org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
class SincronizadorDePreciosTest {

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
    @Autowired ApplicationEvents eventosPublicados;

    Escenario e;
    MockRestServiceServer ms;
    SincronizadorDePrecios sincronizador;

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder);
        RestClient.Builder constructor = RestClient.builder();
        ms = MockRestServiceServer.bindTo(constructor).build();
        sincronizador = new SincronizadorDePrecios(new ClientePrecios(constructor, URL, "clave-de-servicio"), precios,
                productos, estaciones, jdbc, eventos, tx);
    }

    private String respuesta(long version, String... precios) {
        return "{\"version\":" + version + ",\"precios\":[" + String.join(",", precios) + "]}";
    }

    private String precio(String sede, String producto, String precio, long version) {
        return "{\"sede\":\"" + sede + "\",\"producto\":\"" + producto + "\",\"precio\":" + precio + ",\"version\":"
                + version + ",\"vigenteDesde\":\"2026-11-25T00:00:00-05:00\",\"origen\":\"AUTOMATICO\"}";
    }

    private long versionGuardada() {
        return jdbc.queryForObject("SELECT version FROM sincronizacion_precios WHERE id = 1", Long.class);
    }

    private BigDecimal vigenteDeLaEstacion() {
        return precios.findByProductoIdAndEstacionIdAndVigenteHastaIsNull(e.producto, e.estacion)
                .map(PrecioProducto::getPrecio).orElse(null);
    }

    @Test
    void aplica_los_precios_nuevos_y_guarda_la_version() {
        ms.expect(requestTo(VIGENTES + "0")).andExpect(header("X-Grifo-Servicio", "clave-de-servicio"))
                .andRespond(withSuccess(respuesta(11, precio(e.estacionCodigo, "V-G90", "17.30", 10),
                        precio(e.estacionCodigo, "V-G90", "17.33", 11)), MediaType.APPLICATION_JSON));
        assertThat(sincronizador.sincronizar()).isEqualTo(2);
        ms.verify();

        assertThat(vigenteDeLaEstacion()).isEqualByComparingTo("17.33");
        PrecioProducto nuevo = precios.findByProductoIdAndEstacionIdAndVigenteHastaIsNull(e.producto, e.estacion)
                .orElseThrow();
        assertThat(nuevo.getVersionPrecios()).isEqualTo(11);
        assertThat(nuevo.getRegistradoPor()).isEqualTo(jdbc.queryForObject(
                "SELECT id FROM usuario WHERE username = 'servicio.precios'", Integer.class));
        assertThat(versionGuardada()).isEqualTo(11);
        // el 17.30 quedó en el historial, cerrado, y el precio de toda la empresa no se tocó
        assertThat(jdbc.queryForObject("SELECT count(*) FROM precio_producto WHERE producto_id = ? AND estacion_id = ?",
                Integer.class, e.producto, e.estacion)).isEqualTo(2);
        assertThat(precios.findByProductoIdAndEstacionIdIsNullAndVigenteHastaIsNull(e.producto).orElseThrow()
                .getPrecio()).isEqualByComparingTo("16.50");
        // el aviso en vivo sale con la estación, después del commit
        assertThat(eventosPublicados.stream(EventosDeOperacion.PrecioCambiado.class)
                .filter(p -> e.estacion == p.estacionId()).map(EventosDeOperacion.PrecioCambiado::precio).toList())
                .hasSize(2).last().isEqualTo(new BigDecimal("17.33"));
    }

    @Test
    void pide_solo_lo_nuevo() {
        jdbc.update("UPDATE sincronizacion_precios SET version = 11 WHERE id = 1");
        ms.expect(requestTo(VIGENTES + "11")).andRespond(withSuccess(respuesta(11), MediaType.APPLICATION_JSON));
        assertThat(sincronizador.sincronizar()).isZero();
        ms.verify();
        assertThat(versionGuardada()).isEqualTo(11);
    }

    @Test
    void una_sede_o_producto_desconocido_se_salta() {
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(14,
                precio("E99", "V-G90", "17.00", 12), precio(e.estacionCodigo, "999", "17.10", 13),
                precio(e.estacionCodigo, "V-G90", "17.33", 14)), MediaType.APPLICATION_JSON));
        assertThat(sincronizador.sincronizar()).isEqualTo(1);
        assertThat(vigenteDeLaEstacion()).isEqualByComparingTo("17.33");
        assertThat(versionGuardada()).isEqualTo(14);
    }

    @Test
    void un_precio_igual_al_vigente_de_la_estacion_no_abre_otra_fila() {
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(20,
                precio(e.estacionCodigo, "V-G90", "17.33", 20)), MediaType.APPLICATION_JSON));
        sincronizador.sincronizar();
        ms.reset();
        ms.expect(requestTo(VIGENTES + "20")).andRespond(withSuccess(respuesta(21,
                precio(e.estacionCodigo, "V-G90", "17.33", 21)), MediaType.APPLICATION_JSON));
        assertThat(sincronizador.sincronizar()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM precio_producto WHERE producto_id = ? AND estacion_id = ?",
                Integer.class, e.producto, e.estacion)).isEqualTo(1);
        assertThat(versionGuardada()).isEqualTo(21);
    }

    @Test
    void si_ms_precios_no_responde_no_lanza_y_se_sigue_vendiendo() throws Exception {
        jdbc.update("UPDATE sincronizacion_precios SET version = 5 WHERE id = 1");
        ms.expect(requestTo(VIGENTES + "5")).andRespond(withServerError());
        assertThatCode(() -> assertThat(sincronizador.sincronizar()).isZero()).doesNotThrowAnyException();

        ms.reset();
        ms.expect(requestTo(VIGENTES + "5")).andRespond(withException(new SocketTimeoutException("lectura lenta")));
        assertThatCode(() -> assertThat(sincronizador.sincronizar()).isZero()).doesNotThrowAnyException();

        ms.reset();
        ms.expect(requestTo(VIGENTES + "5")).andRespond(withStatus(HttpStatus.OK).body("no es json")
                .contentType(MediaType.APPLICATION_JSON));
        assertThatCode(() -> assertThat(sincronizador.sincronizar()).isZero()).doesNotThrowAnyException();
        assertThat(versionGuardada()).isEqualTo(5);

        // una cotización y una venta no llaman a ms-precios (no se espera ninguna llamada) y cobran el precio anterior
        ms.reset();
        ms.expect(never(), requestTo(VIGENTES + "5")).andRespond(withSuccess());
        String operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/ventas/cotizacion").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[{\"mangueraId\":" + e.manguera + ",\"galones\":\"10.000\"}]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].precio").value(16.50));
        ms.verify();
    }

    @Test
    void sin_url_de_ms_precios_no_hace_nada() throws IOException {
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer servidor = MockRestServiceServer.bindTo(constructor).build();
        servidor.expect(never(), requestTo(VIGENTES + "0")).andRespond(withSuccess());
        var apagado = new SincronizadorDePrecios(new ClientePrecios(constructor, "", ""), precios, productos,
                estaciones, jdbc, eventos, tx);
        assertThat(apagado.sincronizar()).isZero();
        servidor.verify();
        assertThat(List.of(apagado.estaActivo())).containsExactly(false);
    }

    // ---------- I1: la API solo avanza hasta lo que recibió ----------

    @Test
    void i1_no_guarda_una_version_mayor_que_la_de_las_filas_que_recibio() {
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(15,
                precio(e.estacionCodigo, "V-G90", "17.30", 10), precio(e.estacionCodigo, "V-G90", "17.33", 12)),
                MediaType.APPLICATION_JSON));
        sincronizador.sincronizar();
        assertThat(versionGuardada()).isEqualTo(12);
        // lo que falta (13 a 15) se pide en la siguiente vuelta
        ms.reset();
        ms.expect(requestTo(VIGENTES + "12")).andRespond(withSuccess(respuesta(15,
                precio(e.estacionCodigo, "V-G90", "17.40", 15)), MediaType.APPLICATION_JSON));
        sincronizador.sincronizar();
        assertThat(versionGuardada()).isEqualTo(15);
        assertThat(vigenteDeLaEstacion()).isEqualByComparingTo("17.40");
    }

    @Test
    void i1_una_respuesta_sin_filas_no_adelanta_la_version() {
        jdbc.update("UPDATE sincronizacion_precios SET version = 5 WHERE id = 1");
        ms.expect(requestTo(VIGENTES + "5")).andRespond(withSuccess(respuesta(40), MediaType.APPLICATION_JSON));
        sincronizador.sincronizar();
        assertThat(versionGuardada()).isEqualTo(5);
    }

    // ---------- I2: lo que la API no conocía se recupera ----------

    private void estacionNueva(String codigo) {
        jdbc.update("INSERT INTO estacion (codigo, nombre, direccion, codigo_sunat) VALUES (?, 'Sede Nueva', 'Av. 1', ?)",
                codigo, "9" + Math.abs(codigo.hashCode() % 900 + 100));
    }

    private BigDecimal vigenteDe(String estacionCodigo) {
        return jdbc.queryForObject("SELECT pp.precio FROM precio_producto pp JOIN estacion es ON es.id = pp.estacion_id"
                + " WHERE es.codigo = ? AND pp.producto_id = ? AND pp.vigente_hasta IS NULL", BigDecimal.class,
                estacionCodigo, e.producto);
    }

    @Test
    void i2_el_precio_de_una_estacion_que_aun_no_existia_se_aplica_cuando_aparece() {
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(30,
                precio("R-NUEVA", "V-G90", "19.90", 30)), MediaType.APPLICATION_JSON));
        assertThat(sincronizador.sincronizar()).isZero();
        assertThat(versionGuardada()).isEqualTo(30);   // la versión avanzó, pero queda anotado lo omitido

        estacionNueva("R-NUEVA");
        ms.reset();
        // en la siguiente vuelta se reconcilia ANTES de pedir lo incremental, sin importar desdeVersion
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(30,
                precio("R-NUEVA", "V-G90", "19.90", 30)), MediaType.APPLICATION_JSON));
        ms.expect(requestTo(VIGENTES + "30")).andRespond(withSuccess(respuesta(30), MediaType.APPLICATION_JSON));
        sincronizador.sincronizar();
        ms.verify();
        assertThat(vigenteDe("R-NUEVA")).isEqualByComparingTo("19.90");
    }

    @Test
    void i2_la_reconciliacion_aplica_lo_que_falta_ignora_lo_viejo_y_es_idempotente() {
        // la API ya tiene la versión 20 (17.33) de la estación
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(20,
                precio(e.estacionCodigo, "V-G90", "17.33", 20)), MediaType.APPLICATION_JSON));
        sincronizador.sincronizar();
        // una respuesta con una versión MÁS VIEJA (por ejemplo, una réplica atrasada) no pisa lo nuevo
        ms.reset();
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(20,
                precio(e.estacionCodigo, "V-G90", "16.00", 15)), MediaType.APPLICATION_JSON));
        assertThat(sincronizador.reconciliar()).isZero();
        assertThat(vigenteDeLaEstacion()).isEqualByComparingTo("17.33");
        // una más nueva sí; dos veces seguidas, no duplica
        for (int vez = 0; vez < 2; vez++) {
            ms.reset();
            ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(21,
                    precio(e.estacionCodigo, "V-G90", "17.50", 21)), MediaType.APPLICATION_JSON));
            assertThat(sincronizador.reconciliar()).isEqualTo(vez == 0 ? 1 : 0);
        }
        assertThat(vigenteDeLaEstacion()).isEqualByComparingTo("17.50");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM precio_producto WHERE producto_id = ? AND estacion_id = ?",
                Integer.class, e.producto, e.estacion)).isEqualTo(2);
    }

    @Test
    void i2_si_ms_precios_vuelve_a_una_version_menor_la_api_reconcilia_y_se_reajusta() {
        jdbc.update("UPDATE sincronizacion_precios SET version = 50 WHERE id = 1");
        precios.save(new PrecioProducto(productos.findById(e.producto).orElseThrow(), new BigDecimal("30.00"),
                java.time.OffsetDateTime.now().minusDays(1), e.admin, e.estacion, 49L));
        ms.expect(requestTo(VIGENTES + "50")).andRespond(withSuccess(respuesta(3), MediaType.APPLICATION_JSON));
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(3,
                precio(e.estacionCodigo, "V-G90", "17.33", 3)), MediaType.APPLICATION_JSON));
        sincronizador.sincronizar();
        ms.verify();
        assertThat(vigenteDeLaEstacion()).isEqualByComparingTo("17.33");
        assertThat(versionGuardada()).isEqualTo(3);
    }

    private Long versionDelPar(String productoCodigo) {
        return jdbc.queryForObject("SELECT pp.version_precios FROM precio_producto pp JOIN producto p ON p.id = pp.producto_id"
                + " WHERE p.codigo = ? AND pp.estacion_id = ? AND pp.vigente_hasta IS NULL", Long.class, productoCodigo,
                e.estacion);
    }

    @Test
    void n1_tras_restaurar_la_base_un_par_de_precio_igual_baja_su_version_y_acepta_la_publicacion_siguiente() {
        jdbc.update("UPDATE sincronizacion_precios SET version = 50 WHERE id = 1");
        precios.save(new PrecioProducto(productos.findById(e.producto).orElseThrow(), new BigDecimal("30.00"),
                java.time.OffsetDateTime.now().minusDays(1), e.admin, e.estacion, 49L));
        precios.flush();
        ms.expect(requestTo(VIGENTES + "50")).andRespond(withSuccess(respuesta(3), MediaType.APPLICATION_JSON));
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(3,
                precio(e.estacionCodigo, "V-G90", "30.00", 3)), MediaType.APPLICATION_JSON));
        sincronizador.sincronizar();
        assertThat(versionGuardada()).isEqualTo(3);
        assertThat(versionDelPar("V-G90")).isEqualTo(3);
        ms.verify();
        ms.reset();
        // ms-precios vuelve a numerar desde ahí: la v4 con otro precio debe aplicarse
        ms.expect(requestTo(VIGENTES + "3")).andRespond(withSuccess(respuesta(4,
                precio(e.estacionCodigo, "V-G90", "31.00", 4)), MediaType.APPLICATION_JSON));
        assertThat(sincronizador.sincronizar()).isEqualTo(1);
        assertThat(vigenteDeLaEstacion()).isEqualByComparingTo("31.00");
        ms.verify();
    }

    @Test
    void n1_tras_restaurar_la_base_un_par_que_la_respuesta_no_trae_tambien_baja_su_version() {
        jdbc.update("UPDATE sincronizacion_precios SET version = 50 WHERE id = 1");
        precios.save(new PrecioProducto(productos.findById(e.producto).orElseThrow(), new BigDecimal("30.00"),
                java.time.OffsetDateTime.now().minusDays(1), e.admin, e.estacion, 49L));
        precios.flush();
        ms.expect(requestTo(VIGENTES + "50")).andRespond(withSuccess(respuesta(3), MediaType.APPLICATION_JSON));
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(3), MediaType.APPLICATION_JSON));
        sincronizador.sincronizar();
        assertThat(versionGuardada()).isEqualTo(3);
        assertThat(versionDelPar("V-G90")).isLessThanOrEqualTo(3L);
        ms.reset();
        ms.expect(requestTo(VIGENTES + "3")).andRespond(withSuccess(respuesta(4,
                precio(e.estacionCodigo, "V-G90", "31.00", 4)), MediaType.APPLICATION_JSON));
        assertThat(sincronizador.sincronizar()).isEqualTo(1);
        assertThat(vigenteDeLaEstacion()).isEqualByComparingTo("31.00");
    }

    @Test
    void n1_si_la_reconciliacion_falla_el_cursor_no_se_reajusta_y_se_reintenta_en_el_ciclo_siguiente() {
        jdbc.update("UPDATE sincronizacion_precios SET version = 50 WHERE id = 1");
        precios.save(new PrecioProducto(productos.findById(e.producto).orElseThrow(), new BigDecimal("30.00"),
                java.time.OffsetDateTime.now().minusDays(1), e.admin, e.estacion, 49L));
        precios.flush();
        ms.expect(requestTo(VIGENTES + "50")).andRespond(withSuccess(respuesta(3), MediaType.APPLICATION_JSON));
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withServerError());
        assertThatCode(() -> sincronizador.sincronizar()).doesNotThrowAnyException();
        assertThat(versionGuardada()).isEqualTo(50);
        ms.reset();
        // siguiente ciclo: ms-precios responde y todo queda consistente
        ms.expect(requestTo(VIGENTES + "50")).andRespond(withSuccess(respuesta(3), MediaType.APPLICATION_JSON));
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(3,
                precio(e.estacionCodigo, "V-G90", "30.00", 3)), MediaType.APPLICATION_JSON));
        sincronizador.sincronizar();
        assertThat(versionGuardada()).isEqualTo(3);
        assertThat(versionDelPar("V-G90")).isEqualTo(3);
        ms.verify();
    }

    @Test
    void m10_un_par_desconocido_se_avisa_una_sola_vez_y_no_en_cada_reconciliacion(
            org.springframework.boot.test.system.CapturedOutput salida) {
        String desconocido = precio("E99", "V-G90", "17.33", 5);
        for (int i = 0; i < 3; i++) {
            ms.reset();
            ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(5, desconocido),
                    MediaType.APPLICATION_JSON));
            sincronizador.reconciliar();
        }
        assertThat(salida.getAll().split("alguno no existe en la API todavía", -1).length - 1).isEqualTo(1);
    }

    // ---------- M8: la cuenta técnica ----------

    @Test
    void m8_si_falta_la_cuenta_tecnica_se_recrea_y_no_se_congelan_los_precios() {
        jdbc.update("UPDATE usuario SET username = 'otro.nombre' WHERE username = 'servicio.precios'");
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(8,
                precio(e.estacionCodigo, "V-G90", "17.33", 8)), MediaType.APPLICATION_JSON));
        assertThat(sincronizador.sincronizar()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM usuario WHERE username = 'servicio.precios' AND NOT activo",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void m8_la_cuenta_tecnica_no_aparece_ni_se_puede_tocar_desde_usuarios() throws Exception {
        String admin = Escenario.entrar(mvc, "v.admin");
        Integer id = jdbc.queryForObject("SELECT id FROM usuario WHERE username = 'servicio.precios'", Integer.class);
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/usuarios")
                .header("Authorization", "Bearer " + admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username=='servicio.precios')]").isEmpty());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/v1/usuarios/" + id)
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rol\":\"ADMIN\",\"activo\":true}")).andExpect(status().isNotFound());
    }

    // ---------- I7: un precio de emergencia es un precio publicado como cualquier otro ----------

    @Test
    void i7_un_precio_de_emergencia_y_la_reanudacion_automatica_se_aplican_como_cualquier_otro() {
        String emergencia = "{\"sede\":\"" + e.estacionCodigo + "\",\"producto\":\"V-G90\",\"precio\":25.00,"
                + "\"version\":40,\"vigenteDesde\":\"2026-11-25T10:00:00-05:00\",\"origen\":\"MANUAL_EMERGENCIA\"}";
        ms.expect(requestTo(VIGENTES + "0")).andRespond(withSuccess(respuesta(40, emergencia),
                MediaType.APPLICATION_JSON));
        assertThat(sincronizador.sincronizar()).isEqualTo(1);
        assertThat(vigenteDeLaEstacion()).isEqualByComparingTo("25.00");
        assertThat(versionGuardada()).isEqualTo(40);

        ms.reset();
        ms.expect(requestTo(VIGENTES + "40")).andRespond(withSuccess(respuesta(41,
                precio(e.estacionCodigo, "V-G90", "17.43", 41)), MediaType.APPLICATION_JSON));
        assertThat(sincronizador.sincronizar()).isEqualTo(1);
        assertThat(vigenteDeLaEstacion()).isEqualByComparingTo("17.43");
        assertThat(versionGuardada()).isEqualTo(41);
    }
}
