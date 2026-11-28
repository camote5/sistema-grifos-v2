package pe.edu.tecsup.grifo.comun;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerConfig;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

/** Los umbrales comunes de los cortacircuitos (docs/v2/backend.md 4.25) y qué cuenta como falla. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class CortacircuitosTest {

    @Autowired CircuitBreakerRegistry cortacircuitos;
    @Autowired MockMvc mvc;

    @Test
    void un_cortacircuito_abierto_no_tumba_la_salud_del_servicio_y_se_ve_en_ella() throws Exception {
        CircuitBreaker cb = cortacircuitos.circuitBreaker("salud-de-prueba");
        cb.transitionToOpenState();
        try {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/actuator/health"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.status").value("UP"))
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                            .jsonPath("$.components.circuitBreakers.details['salud-de-prueba'].details.state")
                            .value("OPEN"));
        } finally {
            cb.reset();
        }
    }

    @Test
    void cada_cambio_de_estado_deja_una_linea_en_el_log(CapturedOutput salida) {
        CircuitBreaker cb = cortacircuitos.circuitBreaker("log-de-prueba");
        cb.transitionToOpenState();
        cb.transitionToHalfOpenState();
        cb.transitionToClosedState();
        assertThat(salida.getOut()).contains("Cortacircuito «log-de-prueba» ABIERTO")
                .contains("Cortacircuito «log-de-prueba» cerrado");
    }

    @Test
    void los_umbrales_son_los_del_diseno() {
        CircuitBreakerConfig config = cortacircuitos.circuitBreaker("decolecta").getCircuitBreakerConfig();
        assertThat(config.getSlidingWindowSize()).isEqualTo(10);
        assertThat(config.getMinimumNumberOfCalls()).isEqualTo(5);
        assertThat(config.getFailureRateThreshold()).isEqualTo(50f);
        assertThat(config.getPermittedNumberOfCallsInHalfOpenState()).isEqualTo(3);
        assertThat(config.getWaitIntervalFunctionInOpenState().apply(1)).isEqualTo(Duration.ofSeconds(30).toMillis());
        assertThat(config.isAutomaticTransitionFromOpenToHalfOpenEnabled()).isTrue();
    }

    @Test
    void una_respuesta_4xx_no_cuenta_como_falla_y_un_corte_o_un_5xx_si() {
        CircuitBreaker cb = cortacircuitos.circuitBreaker("prueba-de-fallas");
        var cuenta = cb.getCircuitBreakerConfig().getRecordExceptionPredicate();
        var ignora = cb.getCircuitBreakerConfig().getIgnoreExceptionPredicate();
        assertThat(ignora.test(HttpClientErrorException.create(org.springframework.http.HttpStatus.NOT_FOUND, "", null,
                null, null))).isTrue();
        assertThat(ignora.test(new ResourceAccessException("sin conexion"))).isFalse();
        assertThat(cuenta.test(new ResourceAccessException("sin conexion"))).isTrue();
        assertThat(ignora.test(HttpServerErrorException.create(org.springframework.http.HttpStatus.BAD_GATEWAY, "",
                null, null, null))).isFalse();
    }
}
