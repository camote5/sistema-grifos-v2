package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClientException;
import pe.edu.tecsup.grifo.comun.CircuitoAbiertoException;

/**
 * El cortacircuito «centro» sobre el cliente real de la celda: con el centro caído, el latido y el envío dejan de
 * llamarlo y lo pendiente se queda en la bandeja (docs/v2/backend.md 4.25). Las tareas programadas no corren aquí.
 */
@SpringBootTest(properties = {"grifo.sede.codigo=E01", "grifo.sede.serie=1", "grifo.central.clave=clave-de-la-celda",
        "grifo.central.envio.espera-inicial=PT6H", "grifo.central.latido.espera-inicial=PT6H"})
class CortacircuitoDelCentroTest {

    static final AtomicInteger llamadas = new AtomicInteger();
    static volatile int estado = 503;
    static HttpServer centro;

    @DynamicPropertySource
    static void centroFalso(DynamicPropertyRegistry propiedades) throws IOException {
        centro = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        centro.createContext("/", pedido -> {
            llamadas.incrementAndGet();
            pedido.getRequestBody().readAllBytes();
            byte[] cuerpo = (pedido.getRequestURI().getPath().endsWith("/latido")
                    ? "{\"version\":1,\"sede\":{\"codigo\":\"E01\",\"numeroSerie\":1,\"bloqueada\":false},\"ordenes\":[]}"
                    : "{\"recibidas\":0,\"ignoradas\":0}").getBytes(StandardCharsets.UTF_8);
            pedido.getResponseHeaders().add("Content-Type", "application/json");
            pedido.sendResponseHeaders(estado, cuerpo.length);
            pedido.getResponseBody().write(cuerpo);
            pedido.close();
        });
        centro.start();
        propiedades.add("grifo.central.url", () -> "http://127.0.0.1:" + centro.getAddress().getPort());
    }

    @AfterAll
    static void apagar() {
        centro.stop(0);
    }

    @Autowired ClienteCentral cliente;
    @Autowired CircuitBreakerRegistry cortacircuitos;

    private static final ClienteCentral.Latido LATIDO = new ClienteCentral.Latido(1, "abc1234", null, 0, false, 1,
            List.of());
    private static final ClienteCentral.Lote LOTE = new ClienteCentral.Lote(1, 1, List.of());

    @BeforeEach
    void cerrado() {
        cortacircuitos.circuitBreaker("centro").reset();
        llamadas.set(0);
        estado = 503;
    }

    @Test
    void con_el_centro_caido_el_latido_y_el_envio_dejan_de_llamarlo() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> cliente.latir(LATIDO)).isInstanceOf(HttpServerErrorException.class);
        }
        assertThat(cortacircuitos.circuitBreaker("centro").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        // el fallback es una RestClientException: el latido y el envío la tratan como la caída de siempre
        assertThatThrownBy(() -> cliente.latir(LATIDO)).isInstanceOf(CircuitoAbiertoException.class)
                .isInstanceOf(RestClientException.class);
        assertThatThrownBy(() -> cliente.enviar(LOTE)).isInstanceOf(CircuitoAbiertoException.class);
        assertThat(llamadas.get()).isEqualTo(5);
    }

    @Test
    void un_lote_rechazado_con_400_llega_tal_cual_y_no_abre_el_cortacircuito() {
        estado = 400;
        for (int i = 0; i < 8; i++) {
            // la bandeja necesita ver el BadRequest para apartar la fila que el centro no acepta
            assertThatThrownBy(() -> cliente.enviar(LOTE)).isInstanceOf(HttpClientErrorException.BadRequest.class);
        }
        assertThat(cortacircuitos.circuitBreaker("centro").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(llamadas.get()).isEqualTo(8);
    }

    @Test
    void cuando_el_centro_vuelve_el_cortacircuito_se_cierra_y_el_envio_pasa() {
        CircuitBreaker cb = cortacircuitos.circuitBreaker("centro");
        cb.transitionToOpenState();
        cb.transitionToHalfOpenState();
        estado = 200;
        assertThat(cliente.enviar(LOTE).recibidas()).isZero();
        assertThat(cliente.latir(LATIDO).ordenes()).isEmpty();
        assertThat(cliente.enviar(LOTE).recibidas()).isZero();
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
}
