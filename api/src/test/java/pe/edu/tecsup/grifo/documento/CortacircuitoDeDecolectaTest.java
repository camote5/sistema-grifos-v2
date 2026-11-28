package pe.edu.tecsup.grifo.documento;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import pe.edu.tecsup.grifo.documento.ConsultaDocumento.Respuesta;
import pe.edu.tecsup.grifo.documento.ConsultaDocumento.Resultado;
import tools.jackson.databind.json.JsonMapper;

/**
 * El cortacircuito «decolecta»: con el proveedor de DNI y RUC caído, quien atiende recibe el error temporal de siempre
 * sin esperar el tiempo completo de cada consulta (docs/v2/backend.md 4.25).
 */
class CortacircuitoDeDecolectaTest {

    final AtomicInteger llamadas = new AtomicInteger();
    volatile int estado = 500;
    HttpServer decolecta;
    CircuitBreakerRegistry cortacircuitos;
    ConsultaDecolecta consulta;

    @BeforeEach
    void preparar() throws IOException {
        decolecta = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        decolecta.createContext("/", pedido -> {
            llamadas.incrementAndGet();
            byte[] cuerpo = "{\"full_name\":\"QUISPE MAMANI ROSA\"}".getBytes(StandardCharsets.UTF_8);
            pedido.sendResponseHeaders(estado, cuerpo.length);
            pedido.getResponseBody().write(cuerpo);
            pedido.close();
        });
        decolecta.start();
        // los mismos umbrales de application.properties
        cortacircuitos = CircuitBreakerRegistry.of(CircuitBreakerConfig.custom().slidingWindowSize(10)
                .minimumNumberOfCalls(5).failureRateThreshold(50).waitDurationInOpenState(Duration.ofSeconds(30))
                .permittedNumberOfCallsInHalfOpenState(3).build());
        consulta = new ConsultaDecolecta(new ConfiguracionDocumentos(
                "http://127.0.0.1:" + decolecta.getAddress().getPort(), "token-de-prueba", null, null,
                Duration.ofSeconds(2)), JsonMapper.builder().build(), cortacircuitos);
    }

    @AfterEach
    void apagar() {
        decolecta.stop(0);
    }

    private CircuitBreaker.State estadoDelCortacircuito() {
        return cortacircuitos.circuitBreaker("decolecta").getState();
    }

    @Test
    void tras_cinco_fallas_ya_no_consulta_y_responde_el_error_temporal_de_siempre() {
        for (int i = 0; i < 5; i++) {
            Respuesta r = consulta.consultarDni("12345678");
            assertThat(r.resultado()).isEqualTo(Resultado.ERROR_TEMPORAL);
            assertThat(r.mensaje()).isEqualTo("El proveedor de consultas respondió HTTP 500");
        }
        assertThat(estadoDelCortacircuito()).isEqualTo(CircuitBreaker.State.OPEN);
        Respuesta sinLlamar = consulta.consultarRuc("20123456789");
        assertThat(sinLlamar.resultado()).isEqualTo(Resultado.ERROR_TEMPORAL);
        assertThat(sinLlamar.mensaje()).isEqualTo("El proveedor de consultas no respondió");
        assertThat(llamadas.get()).isEqualTo(5);
    }

    @Test
    void sin_conexion_tambien_cuenta_como_falla() {
        decolecta.stop(0);
        for (int i = 0; i < 5; i++) {
            assertThat(consulta.consultarDni("12345678").mensaje()).isEqualTo("El proveedor de consultas no respondió");
        }
        assertThat(estadoDelCortacircuito()).isEqualTo(CircuitBreaker.State.OPEN);
    }

    @Test
    void un_documento_inexistente_un_token_rechazado_o_el_cupo_agotado_no_lo_abren() {
        for (int codigo : new int[] {404, 404, 422, 401, 403, 429, 429, 400}) {
            estado = codigo;
            consulta.consultarDni("12345678");
        }
        assertThat(estadoDelCortacircuito()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(llamadas.get()).isEqualTo(8);
    }

    @Test
    void una_consulta_buena_se_lee_como_antes_y_cierra_el_cortacircuito_medio_abierto() {
        CircuitBreaker cb = cortacircuitos.circuitBreaker("decolecta");
        cb.transitionToOpenState();
        cb.transitionToHalfOpenState();
        estado = 200;
        for (int i = 0; i < 3; i++) {
            Respuesta r = consulta.consultarDni("12345678");
            assertThat(r.resultado()).isEqualTo(Resultado.ENCONTRADO);
            assertThat(r.nombre()).isEqualTo("QUISPE MAMANI ROSA");
        }
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
}
