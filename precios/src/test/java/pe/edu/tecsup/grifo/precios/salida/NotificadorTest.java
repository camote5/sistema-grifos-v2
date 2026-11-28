package pe.edu.tecsup.grifo.precios.salida;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.ExpectedCount.never;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.precios.BaseDePruebas;

@SpringBootTest
class NotificadorTest {

    static final String AVISO = "http://api.prueba:8081/api/v1/interno/precios/aviso";

    @Autowired JdbcTemplate jdbc;
    @Autowired EventoSalidaRepository eventos;
    @Autowired PlatformTransactionManager tx;

    RestClient.Builder constructor;
    MockRestServiceServer api;
    Notificador notificador;

    @BeforeEach
    void preparar() {
        BaseDePruebas.limpiar(jdbc);
        constructor = RestClient.builder();
        api = MockRestServiceServer.bindTo(constructor).build();
        notificador = new Notificador(eventos, tx, constructor, "http://api.prueba:8081/", "clave-de-servicio");
    }

    private void evento(long version) {
        jdbc.update("INSERT INTO evento_salida (version, tipo, datos) VALUES (?, 'PRECIO_PUBLICADO', '{}'::jsonb)",
                version);
    }

    private int contar(String sql) {
        return jdbc.queryForObject(sql, Integer.class);
    }

    @Test
    void envia_un_aviso_con_la_mayor_version_y_marca_todos() {
        evento(7);
        evento(9);
        evento(8);
        api.expect(requestTo(AVISO)).andExpect(method(HttpMethod.POST))
                .andExpect(header("X-Grifo-Servicio", "clave-de-servicio"))
                .andExpect(content().json("{\"version\":9}"))
                .andRespond(withStatus(HttpStatus.ACCEPTED));
        assertThat(notificador.enviarPendientes()).isEqualTo(3);
        api.verify();
        assertThat(contar("SELECT count(*) FROM evento_salida WHERE enviado_en IS NOT NULL")).isEqualTo(3);
        // lo ya enviado no se vuelve a enviar
        api.reset();
        api.expect(never(), requestTo(AVISO)).andRespond(withSuccess());
        assertThat(notificador.enviarPendientes()).isZero();
        api.verify();
    }

    @Test
    void el_cuerpo_del_aviso_es_el_que_la_api_espera() throws Exception {
        evento(9);
        java.util.concurrent.atomic.AtomicReference<String> enviado = new java.util.concurrent.atomic.AtomicReference<>();
        api.expect(requestTo(AVISO)).andExpect(request -> enviado.set(
                ((org.springframework.mock.http.client.MockClientHttpRequest) request).getBodyAsString()))
                .andRespond(withStatus(HttpStatus.ACCEPTED));
        notificador.enviarPendientes();
        // M12: el mismo JSON lo consume la prueba de la API (api/src/test/resources/precios/aviso.json)
        java.nio.file.Path aqui = java.nio.file.Path.of("src/test/resources/contrato/aviso.json");
        java.nio.file.Path enLaApi = java.nio.file.Path.of("../api/src/test/resources/precios/aviso.json");
        if (System.getProperty("regenerar") != null) {
            java.nio.file.Files.createDirectories(aqui.getParent());
            java.nio.file.Files.writeString(aqui, enviado.get() + "\n");
            java.nio.file.Files.createDirectories(enLaApi.getParent());
            java.nio.file.Files.writeString(enLaApi, enviado.get() + "\n");
        }
        assertThat(java.nio.file.Files.readString(aqui).trim()).isEqualTo(enviado.get());
        assertThat(java.nio.file.Files.readString(enLaApi).trim()).isEqualTo(enviado.get());
    }

    @Test
    void si_la_api_falla_reintenta_con_espera() {
        evento(7);
        api.expect(requestTo(AVISO)).andRespond(withServerError());
        assertThat(notificador.enviarPendientes()).isZero();
        api.verify();
        assertThat(contar("SELECT intentos FROM evento_salida")).isEqualTo(1);
        assertThat(contar("SELECT count(*) FROM evento_salida WHERE enviado_en IS NULL")).isEqualTo(1);
        OffsetDateTime proximo = jdbc.queryForObject("SELECT proximo_intento FROM evento_salida", OffsetDateTime.class);
        long segundos = ChronoUnit.SECONDS.between(OffsetDateTime.now(), proximo);
        assertThat(segundos).isBetween(0L, 2L);   // ahora + 2^1 s

        // antes de que pase la espera no se vuelve a intentar
        api.reset();
        api.expect(never(), requestTo(AVISO)).andRespond(withSuccess());
        assertThat(notificador.enviarPendientes()).isZero();
        api.verify();
        assertThat(contar("SELECT intentos FROM evento_salida")).isEqualTo(1);

        // vencida la espera, reintenta y, si la API volvió, queda enviado
        jdbc.update("UPDATE evento_salida SET proximo_intento = now() - interval '1 second'");
        api.reset();
        api.expect(requestTo(AVISO)).andRespond(withStatus(HttpStatus.ACCEPTED));
        assertThat(notificador.enviarPendientes()).isEqualTo(1);
        api.verify();
        assertThat(contar("SELECT count(*) FROM evento_salida WHERE enviado_en IS NOT NULL")).isEqualTo(1);
    }

    @Test
    void la_espera_crece_y_no_pasa_de_cinco_minutos() {
        evento(7);
        jdbc.update("UPDATE evento_salida SET intentos = 20");
        api.expect(requestTo(AVISO)).andRespond(withServerError());
        notificador.enviarPendientes();
        OffsetDateTime proximo = jdbc.queryForObject("SELECT proximo_intento FROM evento_salida", OffsetDateTime.class);
        long segundos = ChronoUnit.SECONDS.between(OffsetDateTime.now(), proximo);
        assertThat(segundos).isBetween(295L, 300L);
        assertThat(contar("SELECT intentos FROM evento_salida")).isEqualTo(21);
    }

    @Test
    void un_rechazo_de_la_api_tambien_se_reintenta_sin_lanzar() {
        evento(7);
        api.expect(requestTo(AVISO)).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThat(notificador.enviarPendientes()).isZero();
        assertThat(contar("SELECT intentos FROM evento_salida")).isEqualTo(1);
    }

    // ---------- varias celdas (docs/v2/backend.md 4.19) ----------

    static final String AVISO_E01 = "http://api-e01.prueba:8081/api/v1/interno/precios/aviso";
    static final String AVISO_E02 = "http://api-e02.prueba:8081/api/v1/interno/precios/aviso";

    private Notificador aDosCeldas(String urls) {
        return new Notificador(eventos, tx, constructor, urls, "clave-de-servicio");
    }

    @Test
    void avisa_a_cada_celda() {
        evento(7);
        evento(8);
        Notificador notificador = aDosCeldas("http://api-e01.prueba:8081,http://api-e02.prueba:8081");
        api.expect(requestTo(AVISO_E01)).andExpect(content().json("{\"version\":8}"))
                .andRespond(withStatus(HttpStatus.ACCEPTED));
        api.expect(requestTo(AVISO_E02)).andExpect(content().json("{\"version\":8}"))
                .andRespond(withStatus(HttpStatus.ACCEPTED));

        assertThat(notificador.enviarPendientes()).isEqualTo(2);

        api.verify();
        assertThat(contar("SELECT count(*) FROM evento_salida WHERE enviado_en IS NOT NULL")).isEqualTo(2);
    }

    @Test
    void si_una_celda_falla_las_demas_reciben_el_aviso() {
        evento(7);
        Notificador notificador = aDosCeldas("http://api-e01.prueba:8081,http://api-e02.prueba:8081");
        api.expect(requestTo(AVISO_E01)).andRespond(withServerError());
        api.expect(requestTo(AVISO_E02)).andRespond(withStatus(HttpStatus.ACCEPTED));

        assertThat(notificador.enviarPendientes()).isZero();

        api.verify();   // E02 recibió su aviso aunque E01 falló
        // la tanda sigue pendiente y se reintenta con la espera de siempre
        assertThat(contar("SELECT count(*) FROM evento_salida WHERE enviado_en IS NULL")).isEqualTo(1);
        assertThat(contar("SELECT intentos FROM evento_salida")).isEqualTo(1);
    }

    @Test
    void acepta_espacios_y_barras_finales() {
        evento(7);
        Notificador notificador = aDosCeldas(" http://api-e01.prueba:8081/ , http://api-e02.prueba:8081 ,, ");
        api.expect(requestTo(AVISO_E01)).andRespond(withStatus(HttpStatus.ACCEPTED));
        api.expect(requestTo(AVISO_E02)).andRespond(withStatus(HttpStatus.ACCEPTED));

        assertThat(notificador.enviarPendientes()).isEqualTo(1);

        api.verify();
    }

    @Test
    void sin_eventos_no_llama() {
        api.expect(never(), requestTo(AVISO)).andRespond(withSuccess());
        assertThat(notificador.enviarPendientes()).isZero();
        api.verify();
    }

    @Test
    void sin_url_de_la_api_no_llama_ni_cuenta_intentos() {
        evento(7);
        Notificador sinApi = new Notificador(eventos, tx, constructor, "", "clave-de-servicio");
        api.expect(never(), requestTo(AVISO)).andRespond(withSuccess());
        assertThat(sinApi.enviarPendientes()).isZero();
        api.verify();
        assertThat(contar("SELECT intentos FROM evento_salida")).isZero();
    }

    /** docs/v2/backend.md 4.25: a la sede caída se le deja de avisar; la otra sigue recibiendo y nada se pierde. */
    @Test
    void a_una_sede_caida_se_le_deja_de_avisar_y_la_otra_lo_sigue_recibiendo() {
        var cortacircuitos = io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry.of(
                io.github.resilience4j.circuitbreaker.CircuitBreakerConfig.custom().slidingWindowSize(10)
                        .minimumNumberOfCalls(5).failureRateThreshold(50).build());
        String caida = "http://e01.prueba:8081/api/v1/interno/precios/aviso";
        String sana = "http://e02.prueba:8081/api/v1/interno/precios/aviso";
        notificador = new Notificador(eventos, tx, constructor, "http://e01.prueba:8081,http://e02.prueba:8081",
                "clave-de-servicio", cortacircuitos);
        evento(7);
        for (int pasada = 1; pasada <= 5; pasada++) {
            api.reset();
            api.expect(requestTo(caida)).andRespond(withServerError());
            api.expect(requestTo(sana)).andRespond(withStatus(HttpStatus.ACCEPTED));
            jdbc.update("UPDATE evento_salida SET proximo_intento = now() - interval '1 second'");
            assertThat(notificador.enviarPendientes()).isZero();
            api.verify();
        }
        assertThat(cortacircuitos.circuitBreaker("aviso-e01.prueba:8081").getState())
                .isEqualTo(io.github.resilience4j.circuitbreaker.CircuitBreaker.State.OPEN);
        assertThat(cortacircuitos.circuitBreaker("aviso-e02.prueba:8081").getState())
                .isEqualTo(io.github.resilience4j.circuitbreaker.CircuitBreaker.State.CLOSED);

        // sexta pasada: a la caída ya no se le llama (el servidor falso solo espera a la sana); el evento sigue
        // pendiente y su fallo queda registrado
        api.reset();
        api.expect(requestTo(sana)).andRespond(withStatus(HttpStatus.ACCEPTED));
        jdbc.update("UPDATE evento_salida SET proximo_intento = now() - interval '1 second'");
        assertThat(notificador.enviarPendientes()).isZero();
        api.verify();
        assertThat(contar("SELECT count(*) FROM evento_salida WHERE enviado_en IS NULL")).isEqualTo(1);
        assertThat(contar("SELECT intentos FROM evento_salida")).isEqualTo(6);

        // la sede vuelve: el cortacircuito se cierra y el aviso pendiente por fin sale
        cortacircuitos.circuitBreaker("aviso-e01.prueba:8081").reset();
        api.reset();
        api.expect(requestTo(caida)).andRespond(withStatus(HttpStatus.ACCEPTED));
        api.expect(requestTo(sana)).andRespond(withStatus(HttpStatus.ACCEPTED));
        jdbc.update("UPDATE evento_salida SET proximo_intento = now() - interval '1 second'");
        assertThat(notificador.enviarPendientes()).isEqualTo(1);
        api.verify();
    }

    @Test
    void con_el_servicio_arrancado_los_umbrales_y_la_salud_son_los_del_diseno(
            @Autowired io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry delServicio,
            @Autowired org.springframework.web.context.WebApplicationContext contexto) throws Exception {
        var cb = delServicio.circuitBreaker(Notificador.nombreDelCortacircuito(AVISO));
        assertThat(cb.getName()).isEqualTo("aviso-api.prueba:8081");
        assertThat(cb.getCircuitBreakerConfig().getMinimumNumberOfCalls()).isEqualTo(5);
        cb.transitionToOpenState();
        try {
            org.springframework.test.web.servlet.setup.MockMvcBuilders.webAppContextSetup(contexto).build()
                    .perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/actuator/health"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.status")
                            .value("UP"));
        } finally {
            cb.reset();
        }
    }
}
