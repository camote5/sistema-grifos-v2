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
}
