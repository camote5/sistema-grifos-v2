package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.central.BandejaDeSalida.Fila;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/** La bandeja de salida hacia el centro y su envío por lotes (docs/v2/backend.md 4.21). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BandejaDeSalidaTest {

    private static final String URL = "http://central.prueba:8083";
    private static final String RECIBIDO = "{\"version\":1,\"recibidas\":1,\"ignoradas\":0}";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private BandejaDeSalida bandeja;

    private Escenario e;
    private String operador;

    @BeforeEach
    void unaPlayaConSuCaja() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}")).andExpect(status().isCreated());
    }

    private long vender() throws Exception {
        String venta = mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "100.00")
                                .pago("TARJETA", "65.00").json()))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(venta, "$.id")).longValue();
    }

    private int anotadas(String tabla, long id) {
        return jdbc.queryForObject("SELECT count(*) FROM evento_salida WHERE tabla = ? AND fila_id = ?", Integer.class,
                tabla, id);
    }

    private Fila fila(List<Fila> filas, String tabla, long id) {
        return filas.stream().filter(f -> f.tabla().equals(tabla) && f.id() == id).findFirst().orElseThrow();
    }

    @Test
    void sin_centro_no_se_anota_nada() throws Exception {
        vender();
        jdbc.update("UPDATE producto SET nombre = 'Otro nombre' WHERE id = ?", e.producto);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM evento_salida", Integer.class)).isZero();
    }

    @Test
    void al_activarse_anota_una_sola_vez_todo_lo_que_ya_existia() throws Exception {
        long venta = vender();

        bandeja.activar();
        int trasLaPrimera = bandeja.pendientes();
        bandeja.activar();

        assertThat(bandeja.pendientes()).isEqualTo(trasLaPrimera);
        assertThat(anotadas("venta", venta)).isEqualTo(1);
        assertThat(anotadas("producto", e.producto)).isEqualTo(1);
        assertThat(anotadas("tanque", e.tanque)).isEqualTo(1);
        assertThat(anotadas("estacion", e.estacion)).isEqualTo(1);
        assertThat(anotadas("operador", e.operador)).isEqualTo(1);
    }

    @Test
    void una_venta_se_anota_en_su_misma_transaccion_y_viaja_entera() throws Exception {
        bandeja.activar();
        jdbc.update("DELETE FROM evento_salida");

        long venta = vender();

        assertThat(anotadas("venta", venta)).isGreaterThanOrEqualTo(1);
        var leido = bandeja.leer(300);
        Fila enviada = fila(leido.filas(), "venta", venta);
        assertThat(leido.filas().stream().filter(f -> f.tabla().equals("venta"))).hasSize(1);   // varios eventos, una fila
        assertThat(enviada.borrada()).isFalse();
        assertThat(enviada.datos().get("total").decimalValue()).isEqualByComparingTo("165.00");
        assertThat(enviada.datos().get("detalles")).hasSize(1);
        assertThat(enviada.datos().get("pagos")).hasSize(2);
        assertThat(enviada.datos().get("despachos").get(0).get("manguera_id").asInt()).isEqualTo(e.manguera);
        // con la venta sale su comprobante
        assertThat(leido.filas().stream().map(Fila::tabla)).contains("comprobante");
    }

    @Test
    void los_despachos_de_la_venta_viajan_con_su_tanque_sus_galones_y_su_hora() throws Exception {
        bandeja.activar();
        jdbc.update("DELETE FROM evento_salida");

        long venta = vender();

        var despacho = fila(bandeja.leer(300).filas(), "venta", venta).datos().get("despachos").get(0);
        assertThat(despacho.get("tanque_id").asInt()).isEqualTo(e.tanque);
        assertThat(despacho.get("galones").decimalValue()).isEqualByComparingTo("10.000");
        assertThat(java.time.OffsetDateTime.parse(despacho.get("fecha_hora").asString()).toInstant())
                .isEqualTo(jdbc.queryForObject("SELECT fecha_hora FROM despacho WHERE id = ?", java.sql.Timestamp.class,
                        despacho.get("id").asLong()).toInstant());
        // sigue sin salir nada más del despacho: ni quién despachó ni el precio
        assertThat(despacho.propertyNames()).containsExactlyInAnyOrder("id", "manguera_id", "tanque_id", "galones",
                "fecha_hora");
    }

    @Test
    void lo_que_sale_de_la_sede_no_lleva_nada_sensible() throws Exception {
        bandeja.activar();
        String enviado = bandeja.leer(5000).filas().stream().map(f -> String.valueOf(f.datos())).reduce("", String::concat);

        assertThat(enviado).doesNotContain("password_hash", "pin_hash", "credencial_hash", "dni");
    }

    private long novedad(String tipo) {
        return jdbc.queryForObject("INSERT INTO novedad (tipo, cuando, autor, datos) VALUES (?, now(), 'r.admin',"
                + " '{\"motivo\":\"prueba\"}') RETURNING id", Long.class, tipo);
    }

    @Test
    void laBandejaEnviaLaNovedadYNoElIngresoPendiente() {
        // las que ya existían entran por la carga inicial, salvo el ingreso pendiente
        long antes = novedad("estacion_bloqueada");
        long pendienteAntes = novedad("ingreso_pendiente");
        long activacionAntes = novedad("activacion_pendiente");
        bandeja.activar();
        assertThat(anotadas("novedad", antes)).isEqualTo(1);
        assertThat(anotadas("novedad", pendienteAntes)).isZero();
        assertThat(anotadas("novedad", activacionAntes)).isZero();

        // las nuevas, por su disparador
        jdbc.update("DELETE FROM evento_salida");
        long despues = novedad("precio_cambiado");
        long pendienteDespues = novedad("ingreso_pendiente");
        long activacionDespues = novedad("activacion_pendiente");

        List<Fila> filas = bandeja.leer(300).filas();
        Fila enviada = fila(filas, "novedad", despues);
        assertThat(enviada.borrada()).isFalse();
        assertThat(enviada.datos().get("tipo").asString()).isEqualTo("precio_cambiado");
        assertThat(enviada.datos().get("autor").asString()).isEqualTo("r.admin");
        assertThat(enviada.datos().get("cuando").asString()).isNotBlank();
        assertThat(enviada.datos().get("datos").get("motivo").asString()).isEqualTo("prueba");
        assertThat(filas.stream().filter(f -> f.tabla().equals("novedad") && f.id() == pendienteDespues)).isEmpty();
        assertThat(filas.stream().filter(f -> f.tabla().equals("novedad") && f.id() == activacionDespues)).isEmpty();
    }

    @Test
    void borrar_una_isla_se_anota_como_borrada() {
        bandeja.activar();
        jdbc.update("DELETE FROM evento_salida");
        Integer isla = jdbc.queryForObject("INSERT INTO isla (estacion_id, codigo, nombre) VALUES (?, 'Z9', 'Isla Z9') RETURNING id",
                Integer.class, e.estacion);
        jdbc.update("DELETE FROM isla WHERE id = ?", isla);

        Fila enviada = fila(bandeja.leer(300).filas(), "isla", isla);
        assertThat(enviada.borrada()).isTrue();
        assertThat(enviada.datos()).isNull();
    }

    @Test
    void cambiar_el_nombre_de_un_trabajador_anota_a_su_operador_pero_un_ingreso_no_anota_al_usuario() throws Exception {
        bandeja.activar();
        jdbc.update("DELETE FROM evento_salida");

        Escenario.entrar(mvc, "v.admin");
        assertThat(anotadas("usuario", e.admin)).isZero();

        jdbc.update("UPDATE trabajador SET nombres = 'Rosa María' WHERE id = (SELECT trabajador_id FROM usuario WHERE id = ?)",
                e.operador);
        assertThat(fila(bandeja.leer(300).filas(), "operador", e.operador).datos().get("nombre").asString())
                .isEqualTo("Rosa María Quispe");
    }

    @Test
    void el_tanque_viaja_con_su_stock_y_solo_se_vuelve_a_anotar_si_cambio() throws Exception {
        bandeja.activar();
        jdbc.update("DELETE FROM evento_salida");

        assertThat(bandeja.anotarStockQueCambio()).isGreaterThanOrEqualTo(1);
        Fila tanque = fila(bandeja.leer(5000).filas(), "tanque", e.tanque);
        assertThat(tanque.datos().has("stock_gal")).isTrue();
        assertThat(tanque.datos().get("nivel").asString()).isNotBlank();

        jdbc.update("DELETE FROM evento_salida");
        assertThat(bandeja.anotarStockQueCambio()).isZero();
        vender();
        jdbc.update("DELETE FROM evento_salida");
        assertThat(bandeja.anotarStockQueCambio()).isEqualTo(1);
        assertThat(anotadas("tanque", e.tanque)).isEqualTo(1);
    }

    @Test
    void el_envio_manda_lo_pendiente_con_la_clave_de_la_celda_y_lo_marca_enviado() throws Exception {
        bandeja.activar();
        jdbc.update("DELETE FROM evento_salida");
        long venta = vender();
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer centro = MockRestServiceServer.bindTo(constructor).build();
        centro.expect(requestTo(URL + "/api/v1/celdas/eventos")).andExpect(header("X-Grifo-Celda", "E01"))
                .andExpect(header("X-Grifo-Celda-Clave", "clave-de-la-celda"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.lote").value(1))
                .andExpect(jsonPath("$.filas[?(@.tabla == 'venta')].id").value((int) venta))
                .andExpect(jsonPath("$.filas[?(@.tabla == 'venta')].datos.pagos.length()").value(2))
                .andRespond(withSuccess(RECIBIDO, MediaType.APPLICATION_JSON));
        EnvioAlCentro envio = new EnvioAlCentro(new ClienteCentral(constructor, URL, "clave-de-la-celda", "E01"), bandeja);

        envio.enviarLoPendiente();

        centro.verify();
        assertThat(bandeja.pendientes()).isZero();
        assertThat(jdbc.queryForObject("SELECT lote FROM sincronizacion_central", Long.class)).isEqualTo(1);
        // sin nada nuevo no vuelve a llamar
        envio.enviarLoPendiente();
        centro.verify();
    }

    @Test
    void si_el_centro_no_recibe_lo_pendiente_se_queda_y_sale_en_el_siguiente_intento() throws Exception {
        bandeja.activar();
        jdbc.update("DELETE FROM evento_salida");
        vender();
        int pendientes = bandeja.pendientes();
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer centro = MockRestServiceServer.bindTo(constructor).build();
        centro.expect(requestTo(URL + "/api/v1/celdas/eventos")).andRespond(withServerError());
        centro.expect(requestTo(URL + "/api/v1/celdas/eventos")).andExpect(jsonPath("$.lote").value(1))
                .andRespond(withSuccess(RECIBIDO, MediaType.APPLICATION_JSON));
        EnvioAlCentro envio = new EnvioAlCentro(new ClienteCentral(constructor, URL, "clave-de-la-celda", "E01"), bandeja);

        envio.enviar();   // falla: no lanza, y deja una espera antes de reintentar
        assertThat(bandeja.pendientes()).isGreaterThanOrEqualTo(pendientes);
        envio.enviar();   // todavía en espera: no llama
        envio.enviarLoPendiente();

        centro.verify();
        assertThat(bandeja.pendientes()).isZero();
    }

    @Test
    void una_fila_que_el_centro_rechaza_se_aparta_con_su_error_y_las_demas_siguen_saliendo() throws Exception {
        bandeja.activar();
        bandeja.anotarStockQueCambio();   // para que el envío no sume los tanques a este lote
        jdbc.update("DELETE FROM evento_salida");
        jdbc.update("UPDATE producto SET nombre = 'Gasohol 90 plus' WHERE id = ?", e.producto);
        jdbc.update("UPDATE turno SET nombre = nombre WHERE id = (SELECT min(id) FROM turno)");
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer centro = MockRestServiceServer.bindTo(constructor).build();
        // el lote entero: rechazado. Luego fila por fila: el producto no entra, el turno sí.
        centro.expect(requestTo(URL + "/api/v1/celdas/eventos")).andExpect(jsonPath("$.filas.length()").value(2))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest());
        centro.expect(requestTo(URL + "/api/v1/celdas/eventos")).andExpect(jsonPath("$.filas[0].tabla").value("producto"))
                .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest());
        centro.expect(requestTo(URL + "/api/v1/celdas/eventos")).andExpect(jsonPath("$.filas[0].tabla").value("turno"))
                .andRespond(withSuccess(RECIBIDO, MediaType.APPLICATION_JSON));
        EnvioAlCentro envio = new EnvioAlCentro(new ClienteCentral(constructor, URL, "clave-de-la-celda", "E01"), bandeja);

        envio.enviarLoPendiente();

        centro.verify();
        assertThat(bandeja.pendientes()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evento_salida WHERE tabla = 'producto' AND error IS NOT NULL",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evento_salida WHERE tabla = 'turno' AND error IS NULL"
                + " AND enviado_en IS NOT NULL", Integer.class)).isEqualTo(1);
    }

    @Test
    void sin_centro_configurado_el_envio_apaga_la_bandeja_y_descarta_lo_anotado() throws Exception {
        bandeja.activar();
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer nadie = MockRestServiceServer.bindTo(constructor).build();

        new EnvioAlCentro(new ClienteCentral(constructor, "", "", "E01"), bandeja).enviar();

        nadie.verify();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evento_salida", Integer.class)).isZero();
        vender();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM evento_salida", Integer.class)).isZero();
    }
}
