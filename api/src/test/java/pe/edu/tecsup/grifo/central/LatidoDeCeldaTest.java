package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.estacion.ModoCelda;

/** La celda le late al centro, recibe las órdenes del dueño, las ejecuta y las confirma (docs/v2/backend.md 4.20). */
@SpringBootTest(properties = {"grifo.sede.codigo=E01", "grifo.sede.serie=1"})
@Transactional
class LatidoDeCeldaTest {

    private static final String URL = "http://central.prueba:8083";
    private static final String SIN_ORDENES = "{\"version\":1,\"sede\":{\"codigo\":\"E01\",\"numeroSerie\":1,"
            + "\"bloqueada\":false},\"ordenes\":[]}";

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EstacionRepository estaciones;
    @Autowired
    private EstacionService servicio;
    @Autowired
    private DuenoDelCentro duenos;
    @Autowired
    private ModoCelda celda;

    private MockRestServiceServer centro;
    private LatidoDeCelda latido;

    @BeforeEach
    void preparar() {
        RestClient.Builder constructor = RestClient.builder();
        centro = MockRestServiceServer.bindTo(constructor).build();
        ClienteCentral cliente = new ClienteCentral(constructor, URL, "clave-de-la-celda", "E01");
        latido = new LatidoDeCelda(cliente, celda, estaciones, servicio, duenos, jdbc, "abc1234");
    }

    private static String conOrdenes(String ordenes) {
        return "{\"version\":1,\"sede\":{\"codigo\":\"E01\",\"numeroSerie\":1,\"bloqueada\":true},\"ordenes\":["
                + ordenes + "],\"algoNuevo\":true}";
    }

    private boolean bloqueada() {
        return jdbc.queryForObject("SELECT bloqueada FROM estacion WHERE codigo = 'E01'", Boolean.class);
    }

    @Test
    void el_latido_dice_quien_es_la_celda_y_como_esta() {
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Grifo-Celda", "E01")).andExpect(header("X-Grifo-Celda-Clave", "clave-de-la-celda"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.versionApi").value("abc1234"))
                .andExpect(jsonPath("$.bloqueada").value(false))
                .andExpect(jsonPath("$.numeroSerie").value(1))
                .andExpect(jsonPath("$.confirmaciones").isEmpty())
                .andRespond(withSuccess(SIN_ORDENES, MediaType.APPLICATION_JSON));

        latido.latir();

        centro.verify();
    }

    @Test
    void una_orden_de_bloqueo_se_ejecuta_y_se_confirma_en_el_acto() {
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andRespond(withSuccess(
                conOrdenes("{\"id\":41,\"tipo\":\"BLOQUEAR\",\"motivo\":\"Fuga en la isla 2\",\"creadaPor\":\"ana\"}"),
                MediaType.APPLICATION_JSON));
        // segundo envío, inmediato: confirma la orden y ya informa la sede bloqueada
        centro.expect(requestTo(URL + "/api/v1/celdas/latido"))
                .andExpect(jsonPath("$.bloqueada").value(true))
                .andExpect(jsonPath("$.confirmaciones[0].orden").value(41))
                .andExpect(jsonPath("$.confirmaciones[0].resultado").value("OK"))
                .andRespond(withSuccess(SIN_ORDENES, MediaType.APPLICATION_JSON));

        latido.latir();

        centro.verify();
        assertThat(bloqueada()).isTrue();
        assertThat(jdbc.queryForObject("SELECT e.bloqueo_motivo || '|' || u.username FROM estacion e"
                + " JOIN usuario u ON u.id = e.bloqueada_por WHERE e.codigo = 'E01'", String.class))
                .isEqualTo("Fuga en la isla 2|ana@centro");
    }

    @Test
    void una_orden_de_desbloqueo_levanta_el_bloqueo() {
        Short id = jdbc.queryForObject("SELECT id FROM estacion WHERE codigo = 'E01'", Short.class);
        servicio.cambiarBloqueo(id, true, "Prueba", duenos.usuarioDe("ana").getId());
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andExpect(jsonPath("$.bloqueada").value(true))
                .andRespond(withSuccess(conOrdenes("{\"id\":42,\"tipo\":\"DESBLOQUEAR\",\"creadaPor\":\"ana\"}"),
                        MediaType.APPLICATION_JSON));
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andExpect(jsonPath("$.bloqueada").value(false))
                .andRespond(withSuccess(SIN_ORDENES, MediaType.APPLICATION_JSON));

        latido.latir();

        centro.verify();
        assertThat(bloqueada()).isFalse();
    }

    @Test
    void una_orden_que_esta_version_no_conoce_se_confirma_como_no_soportada_y_no_se_repite() {
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andRespond(withSuccess(
                conOrdenes("{\"id\":43,\"tipo\":\"APAGAR_SURTIDORES\",\"creadaPor\":\"ana\"}"), MediaType.APPLICATION_JSON));
        centro.expect(requestTo(URL + "/api/v1/celdas/latido"))
                .andExpect(jsonPath("$.confirmaciones[0].orden").value(43))
                .andExpect(jsonPath("$.confirmaciones[0].resultado").value("NO_SOPORTADA: APAGAR_SURTIDORES"))
                .andRespond(withSuccess(SIN_ORDENES, MediaType.APPLICATION_JSON));

        latido.latir();

        centro.verify();
        assertThat(bloqueada()).isFalse();
    }

    @Test
    void si_la_confirmacion_no_llega_la_orden_no_se_ejecuta_dos_veces_y_se_confirma_despues() {
        String orden = conOrdenes("{\"id\":44,\"tipo\":\"BLOQUEAR\",\"motivo\":\"Inspección\",\"creadaPor\":\"ana\"}");
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andRespond(withSuccess(orden, MediaType.APPLICATION_JSON));
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andRespond(withServerError());   // se pierde la confirmación
        // siguiente latido: el centro la entrega otra vez; la celda solo la confirma
        centro.expect(requestTo(URL + "/api/v1/celdas/latido"))
                .andExpect(jsonPath("$.confirmaciones[0].orden").value(44))
                .andRespond(withSuccess(orden, MediaType.APPLICATION_JSON));
        centro.expect(requestTo(URL + "/api/v1/celdas/latido"))
                .andExpect(jsonPath("$.confirmaciones").isEmpty())
                .andRespond(withSuccess(SIN_ORDENES, MediaType.APPLICATION_JSON));

        latido.latir();
        // el administrador de la sede levanta el bloqueo mientras tanto
        Short id = jdbc.queryForObject("SELECT id FROM estacion WHERE codigo = 'E01'", Short.class);
        servicio.cambiarBloqueo(id, false, null, null);
        latido.latir();
        latido.latir();

        centro.verify();
        assertThat(bloqueada()).isFalse();
    }

    @Test
    void una_orden_que_falla_al_ejecutarse_se_reintenta_y_solo_tras_cinco_fallos_se_confirma_el_error() {
        EstacionService roto = org.mockito.Mockito.mock(EstacionService.class);
        org.mockito.Mockito.when(roto.cambiarBloqueo(org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any())).thenThrow(new IllegalStateException("la base no respondió"));
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer otro = MockRestServiceServer.bindTo(constructor).build();
        LatidoDeCelda conFallas = new LatidoDeCelda(new ClienteCentral(constructor, URL, "clave-de-la-celda", "E01"), celda,
                estaciones, roto, duenos, jdbc, "abc1234");
        String orden = conOrdenes("{\"id\":45,\"tipo\":\"BLOQUEAR\",\"motivo\":\"Fuga\",\"creadaPor\":\"ana\"}");
        // cuatro latidos: falla y no confirma nada (el centro la sigue entregando)
        for (int i = 0; i < 4; i++) {
            otro.expect(requestTo(URL + "/api/v1/celdas/latido")).andExpect(jsonPath("$.confirmaciones").isEmpty())
                    .andRespond(withSuccess(orden, MediaType.APPLICATION_JSON));
        }
        // quinto: falla otra vez y ahora sí confirma el error para que el dueño lo vea
        otro.expect(requestTo(URL + "/api/v1/celdas/latido")).andExpect(jsonPath("$.confirmaciones").isEmpty())
                .andRespond(withSuccess(orden, MediaType.APPLICATION_JSON));
        otro.expect(requestTo(URL + "/api/v1/celdas/latido"))
                .andExpect(jsonPath("$.confirmaciones[0].orden").value(45))
                .andExpect(jsonPath("$.confirmaciones[0].resultado").value("ERROR: la base no respondió"))
                .andRespond(withSuccess(SIN_ORDENES, MediaType.APPLICATION_JSON));

        for (int i = 0; i < 5; i++) {
            conFallas.latir();
        }

        otro.verify();
    }

    @Test
    void una_orden_ya_ejecutada_no_se_repite_aunque_la_celda_se_reinicie_antes_de_confirmarla() {
        String orden = conOrdenes("{\"id\":46,\"tipo\":\"BLOQUEAR\",\"motivo\":\"Inspección\",\"creadaPor\":\"ana\"}");
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andRespond(withSuccess(orden, MediaType.APPLICATION_JSON));
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andRespond(withServerError());   // se pierde la confirmación
        latido.latir();
        // el administrador levanta el bloqueo y la API se reinicia: lo que estaba en memoria se pierde
        Short id = jdbc.queryForObject("SELECT id FROM estacion WHERE codigo = 'E01'", Short.class);
        servicio.cambiarBloqueo(id, false, null, null);
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer despues = MockRestServiceServer.bindTo(constructor).build();
        despues.expect(requestTo(URL + "/api/v1/celdas/latido"))
                .andExpect(jsonPath("$.confirmaciones[0].orden").value(46))
                .andExpect(jsonPath("$.confirmaciones[0].resultado").value("OK"))
                .andRespond(withSuccess(orden, MediaType.APPLICATION_JSON));

        new LatidoDeCelda(new ClienteCentral(constructor, URL, "clave-de-la-celda", "E01"), celda, estaciones, servicio,
                duenos, jdbc, "abc1234").latir();

        despues.verify();
        assertThat(bloqueada()).isFalse();
    }

    @Test
    void una_orden_ya_confirmada_que_el_centro_vuelve_a_entregar_se_confirma_otra_vez_sin_ejecutarla() {
        jdbc.update("INSERT INTO orden_del_centro (id, tipo, resultado, confirmada_en) VALUES (47, 'BLOQUEAR', 'OK', now())");
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andExpect(jsonPath("$.confirmaciones").isEmpty())
                .andRespond(withSuccess(conOrdenes("{\"id\":47,\"tipo\":\"BLOQUEAR\",\"motivo\":\"x\",\"creadaPor\":\"ana\"}"),
                        MediaType.APPLICATION_JSON));
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andExpect(jsonPath("$.confirmaciones[0].orden").value(47))
                .andRespond(withSuccess(SIN_ORDENES, MediaType.APPLICATION_JSON));

        latido.latir();

        centro.verify();
        assertThat(bloqueada()).isFalse();
    }

    @Test
    void una_orden_con_un_id_conocido_pero_de_otro_tipo_es_una_orden_nueva_y_se_ejecuta() {
        // el centro se restauró y volvió a usar el número: no es la orden que esta sede recuerda
        jdbc.update("INSERT INTO orden_del_centro (id, tipo, resultado, confirmada_en) VALUES (48, 'DESBLOQUEAR', 'OK', now())");
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andRespond(withSuccess(
                conOrdenes("{\"id\":48,\"tipo\":\"BLOQUEAR\",\"motivo\":\"Fuga\",\"creadaPor\":\"ana\"}"), MediaType.APPLICATION_JSON));
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andExpect(jsonPath("$.confirmaciones[0].orden").value(48))
                .andRespond(withSuccess(SIN_ORDENES, MediaType.APPLICATION_JSON));

        latido.latir();

        centro.verify();
        assertThat(bloqueada()).isTrue();
    }

    @Test
    void el_latido_dice_cuanto_le_falta_enviar_al_centro() {
        jdbc.update("INSERT INTO evento_salida (tabla, fila_id) VALUES ('venta', 1), ('venta', 2), ('producto', 1)");
        jdbc.update("INSERT INTO evento_salida (tabla, fila_id, enviado_en) VALUES ('venta', 3, now())");
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andExpect(jsonPath("$.pendientesDeEnvio").value(3))
                .andRespond(withSuccess(SIN_ORDENES, MediaType.APPLICATION_JSON));

        latido.latir();

        centro.verify();
    }

    @Test
    void con_el_centro_caido_el_latido_no_rompe_nada() {
        centro.expect(requestTo(URL + "/api/v1/celdas/latido")).andRespond(withServerError());

        latido.latir();

        centro.verify();
        assertThat(bloqueada()).isFalse();
    }

    @Test
    void sin_centro_configurado_no_se_envia_nada() {
        RestClient.Builder constructor = RestClient.builder();
        MockRestServiceServer nadie = MockRestServiceServer.bindTo(constructor).build();
        new LatidoDeCelda(new ClienteCentral(constructor, "", "", "E01"), celda, estaciones, servicio, duenos, jdbc, "")
                .latir();
        new LatidoDeCelda(new ClienteCentral(constructor, URL, "", "E01"), celda, estaciones, servicio, duenos, jdbc, "")
                .latir();
        nadie.verify();
    }
}
