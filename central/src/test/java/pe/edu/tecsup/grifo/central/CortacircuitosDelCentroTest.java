package pe.edu.tecsup.grifo.central;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.times;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withForbiddenRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import pe.edu.tecsup.grifo.central.comun.CircuitoAbiertoException;
import pe.edu.tecsup.grifo.central.precios.ClienteDePrecios;
import pe.edu.tecsup.grifo.central.puerta.ClienteDeCeldas;
import pe.edu.tecsup.grifo.central.sede.Sede;

/**
 * Los cortacircuitos del centro (docs/v2/backend.md 4.25): uno por sede y uno para ms-precios. Con el destino caído se
 * deja de llamarlo y la respuesta de respaldo llega en el acto; la caída de una sede no corta a otra.
 */
@TestPropertySource(properties = {"grifo.central.celdas=E01=http://e01.prueba:8081,E02=http://e02.prueba:8081",
        "grifo.central.precios.url=http://precios.prueba:8082", "grifo.central.precios.clave-servicio=clave"})
class CortacircuitosDelCentroTest extends PruebaCentral {

    private static final String RESUMEN = "/api/v1/monitoreo/resumen";
    private static final Sede E01 = new Sede("E01", "Sede E01", (short) 1, "x");
    private static final Sede E02 = new Sede("E02", "Sede E02", (short) 2, "x");
    private static final Sede SIN_DIRECCION = new Sede("E09", "Sede E09", (short) 9, "x");

    @Autowired private ClienteDeCeldas celdas;
    @Autowired private ClienteDePrecios precios;

    private MockRestServiceServer sedes;
    private MockRestServiceServer msPrecios;

    @BeforeEach
    void servidoresFalsos() {
        sedes = MockRestServiceServer.bindTo(celdas.constructor()).ignoreExpectOrder(true).build();
        celdas.reconstruir();
        msPrecios = MockRestServiceServer.bindTo(precios.constructor()).build();
        precios.reconstruir();
    }

    private CircuitBreaker.State estado(String nombre) {
        return cortacircuitos.circuitBreaker(nombre).getState();
    }

    @Test
    void unaSedeCaidaDejaDeLlamarseYNoCortaALaOtra() {
        sedes.expect(times(5), requestTo("http://e01.prueba:8081" + RESUMEN)).andRespond(withServerError());
        sedes.expect(times(2), requestTo("http://e02.prueba:8081" + RESUMEN))
                .andRespond(withSuccess("{\"ventas\":3}", MediaType.APPLICATION_JSON));
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> celdas.get(E01, RESUMEN, "Bearer t")).isInstanceOf(HttpServerErrorException.class);
        }
        assertThat(estado("sede-E01")).isEqualTo(CircuitBreaker.State.OPEN);
        // la sexta ya no llega a la sede: el servidor falso solo esperaba cinco
        assertThatThrownBy(() -> celdas.get(E01, RESUMEN, "Bearer t")).isInstanceOf(CircuitoAbiertoException.class);
        assertThatThrownBy(() -> celdas.post(E01, "/api/v1/estaciones/1/bloqueo", "Bearer t", JSON.createObjectNode()))
                .isInstanceOf(CircuitoAbiertoException.class);

        assertThat(celdas.get(E02, RESUMEN, "Bearer t").path("ventas").asInt()).isEqualTo(3);
        assertThat(celdas.get(E02, RESUMEN, "Bearer t").path("ventas").asInt()).isEqualTo(3);
        assertThat(estado("sede-E02")).isEqualTo(CircuitBreaker.State.CLOSED);
        sedes.verify();
    }

    @Test
    void unaSedeQueRespondeQueNoNoAbreSuCortacircuito() {
        sedes.expect(times(8), requestTo("http://e01.prueba:8081" + RESUMEN)).andRespond(withForbiddenRequest());
        for (int i = 0; i < 8; i++) {
            assertThatThrownBy(() -> celdas.get(E01, RESUMEN, "Bearer t")).isInstanceOf(HttpClientErrorException.class);
        }
        assertThat(estado("sede-E01")).isEqualTo(CircuitBreaker.State.CLOSED);
        sedes.verify();
    }

    @Test
    void unaSedeSinDireccionEsConfiguracionYNoCuentaComoCaida() {
        for (int i = 0; i < 8; i++) {
            assertThatThrownBy(() -> celdas.get(SIN_DIRECCION, RESUMEN, "Bearer t"))
                    .isInstanceOf(IllegalStateException.class);
        }
        assertThat(cortacircuitos.getAllCircuitBreakers().stream().map(CircuitBreaker::getName))
                .doesNotContain("sede-E09");
    }

    @Test
    void conElCortacircuitoDeUnaSedeAbiertoElResumenDelDuenoLaMuestraSinConexionEnElActo() throws Exception {
        sede("E01");
        sede("E02");
        cortacircuitos.circuitBreaker("sede-E01").transitionToOpenState();
        sedes.expect(times(1), requestTo("http://e02.prueba:8081" + RESUMEN)).andRespond(withServerError());
        mvc.perform(get("/api/v1/monitoreo/resumen").header("Authorization", dueno())).andExpect(status().isOk())
                .andExpect(jsonPath("$.estaciones").value(2))
                .andExpect(jsonPath("$.detalle[0].alertas[0]").value(org.hamcrest.Matchers.startsWith(
                        "Sin conexión con la sede")));
        sedes.verify();   // a E01 no se le llamó
    }

    @Test
    void msPreciosCaidoDejaDeLlamarseYLaSaludDelCentroSigueArriba() throws Exception {
        msPrecios.expect(times(5), requestTo("http://precios.prueba:8082/api/v1/interno/panorama"))
                .andRespond(withServerError());
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(precios::panorama).isInstanceOf(HttpServerErrorException.class);
        }
        assertThat(estado("precios")).isEqualTo(CircuitBreaker.State.OPEN);
        assertThatThrownBy(precios::panorama).isInstanceOf(CircuitoAbiertoException.class);
        msPrecios.verify();

        cortacircuitos.circuitBreaker("sede-E01").transitionToOpenState();
        mvc.perform(get("/actuator/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.circuitBreakers.details.precios.details.state").value("OPEN"))
                .andExpect(jsonPath("$.components.circuitBreakers.details['sede-E01'].details.state").value("OPEN"));
    }
}
