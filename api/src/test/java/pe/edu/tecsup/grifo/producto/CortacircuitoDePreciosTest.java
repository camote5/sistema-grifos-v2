package pe.edu.tecsup.grifo.producto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.sun.net.httpserver.HttpServer;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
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
import pe.edu.tecsup.grifo.comun.CircuitoAbiertoException;

/**
 * El cortacircuito «precios» sobre el cliente real de Spring (el que lleva la anotación): con ms-precios fallando deja
 * de llamarlo y responde con el fallback en el acto (docs/v2/backend.md 4.25).
 */
@SpringBootTest
class CortacircuitoDePreciosTest {

    static final AtomicInteger llamadas = new AtomicInteger();
    static volatile int estado = 502;
    static HttpServer msPrecios;

    @DynamicPropertySource
    static void msPreciosFalso(DynamicPropertyRegistry propiedades) throws IOException {
        msPrecios = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        msPrecios.createContext("/", pedido -> {
            llamadas.incrementAndGet();
            byte[] cuerpo = "{\"version\":7,\"precios\":[]}".getBytes(StandardCharsets.UTF_8);
            pedido.getResponseHeaders().add("Content-Type", "application/json");
            pedido.sendResponseHeaders(estado, cuerpo.length);
            pedido.getResponseBody().write(cuerpo);
            pedido.close();
        });
        msPrecios.start();
        propiedades.add("grifo.precios.url", () -> "http://127.0.0.1:" + msPrecios.getAddress().getPort());
        propiedades.add("grifo.precios.clave-servicio", () -> "clave-de-servicio");
    }

    @AfterAll
    static void apagar() {
        msPrecios.stop(0);
    }

    @Autowired ClientePrecios cliente;
    @Autowired CircuitBreakerRegistry cortacircuitos;

    @BeforeEach
    void cerrado() {
        cortacircuitos.circuitBreaker("precios").reset();
        llamadas.set(0);
        estado = 502;
    }

    @Test
    void tras_cinco_fallas_ya_no_llama_a_ms_precios_y_responde_con_el_fallback() {
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> cliente.vigentes(0)).isInstanceOf(HttpServerErrorException.class);
        }
        assertThat(cortacircuitos.circuitBreaker("precios").getState()).isEqualTo(CircuitBreaker.State.OPEN);
        assertThatThrownBy(() -> cliente.vigentes(0)).isInstanceOf(CircuitoAbiertoException.class);
        assertThat(llamadas.get()).isEqualTo(5);
    }

    @Test
    void un_4xx_no_abre_el_cortacircuito_y_llega_tal_cual() {
        estado = 403;
        for (int i = 0; i < 8; i++) {
            assertThatThrownBy(() -> cliente.vigentes(0)).isInstanceOf(HttpClientErrorException.Forbidden.class);
        }
        assertThat(cortacircuitos.circuitBreaker("precios").getState()).isEqualTo(CircuitBreaker.State.CLOSED);
        assertThat(llamadas.get()).isEqualTo(8);
    }

    @Test
    void medio_abierto_se_cierra_solo_cuando_ms_precios_vuelve_a_responder() {
        CircuitBreaker cb = cortacircuitos.circuitBreaker("precios");
        cb.transitionToOpenState();
        cb.transitionToHalfOpenState();
        estado = 200;
        for (int i = 0; i < 3; i++) {
            assertThat(cliente.vigentes(0).version()).isEqualTo(7);
        }
        assertThat(cb.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }
}
