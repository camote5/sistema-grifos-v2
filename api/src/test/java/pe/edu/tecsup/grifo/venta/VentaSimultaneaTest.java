package pe.edu.tecsup.grifo.venta;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * La misma venta (mismo uuid) enviada dos veces a la vez se registra una sola vez: una petición
 * responde 201 y la otra 200 con la misma venta, no 409. Transacciones reales; borra lo suyo.
 * Las dos peticiones salen juntas de una barrera y la segunda espera a la primera en el
 * correlativo de la serie, así que sin el bloqueo por uuid las dos pasan la consulta por uuid.
 */
@SpringBootTest
@AutoConfigureMockMvc
class VentaSimultaneaTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String operador;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder, "s", false);
        operador = Escenario.entrar(mvc, "s.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":100}"))
                .andExpect(status().isCreated());
    }

    @AfterEach
    void limpiar() {
        e.limpiar(jdbc);
    }

    @Test
    void dosPeticionesConElMismoUuidRegistranUnaVentaYResponden201Y200() throws Exception {
        VentaJson venta = VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00");
        CyclicBarrier salida = new CyclicBarrier(2);
        Callable<String[]> envio = () -> {
            salida.await(10, SECONDS);
            var respuesta = mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                    .contentType(MediaType.APPLICATION_JSON).content(venta.json())).andReturn().getResponse();
            return new String[] {String.valueOf(respuesta.getStatus()), respuesta.getContentAsString()};
        };
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        List<String[]> respuestas = new ArrayList<>();
        try {
            Future<String[]> a = hilos.submit(envio);
            Future<String[]> b = hilos.submit(envio);
            respuestas.add(a.get(30, SECONDS));
            respuestas.add(b.get(30, SECONDS));
        } finally {
            hilos.shutdownNow();
        }

        assertThat(respuestas).extracting(r -> r[0]).containsExactlyInAnyOrder("201", "200");
        assertThat(respuestas.stream().map(r -> ((Number) JsonPath.read(r[1], "$.id")).longValue()).distinct())
                .hasSize(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM venta WHERE uuid = ?", Long.class, venta.uuid()))
                .isEqualTo(1L);
    }
}
