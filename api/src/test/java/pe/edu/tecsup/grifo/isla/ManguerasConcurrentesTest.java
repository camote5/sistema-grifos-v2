package pe.edu.tecsup.grifo.isla;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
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
import pe.edu.tecsup.grifo.prueba.Playa;

/** Dos administradores conectan a la vez una manguera al mismo ramal: uno gana y el otro recibe 409 (con commits). */
@SpringBootTest
@AutoConfigureMockMvc
class ManguerasConcurrentesTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder, "m", false);
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM historial_configuracion WHERE usuario_id = ?", e.admin);
        jdbc.update("DELETE FROM manguera WHERE surtidor_id IN (SELECT id FROM surtidor WHERE isla_id IN (?, ?)) "
                + "AND id NOT IN (?, ?)", e.isla, e.otraIsla, e.manguera, e.mangueraOtraIsla);
        e.limpiar(jdbc);
    }

    @Test
    void conexionesSimultaneasAlMismoRamal() throws Exception {
        String admin = Escenario.entrar(mvc, "m.admin");
        int ramal = Playa.ramal(jdbc, e.tanque);
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        List<Future<Integer>> respuestas = new ArrayList<>();
        for (int isla : new int[] {e.isla, e.otraIsla}) {
            int surtidor = jdbc.queryForObject("SELECT id FROM surtidor WHERE isla_id = ?", Integer.class, isla);
            respuestas.add(hilos.submit(() -> {
                salida.await();
                return mvc.perform(post("/api/v1/islas/" + isla + "/surtidores/" + surtidor + "/mangueras")
                                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                                .content("{\"ramalId\":" + ramal + "}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        salida.countDown();
        List<Integer> estados = new ArrayList<>();
        for (Future<Integer> respuesta : respuestas) {
            estados.add(respuesta.get());
        }
        hilos.shutdown();
        assertThat(estados).containsExactlyInAnyOrder(201, 409);
    }

    @Test
    void dosManguerasALaVezEnElMismoSurtidorTomanNumerosDistintos() throws Exception {
        String admin = Escenario.entrar(mvc, "m.admin");
        int surtidor = jdbc.queryForObject("SELECT id FROM surtidor WHERE isla_id = ?", Integer.class, e.isla);
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        List<Future<Integer>> respuestas = new ArrayList<>();
        for (int ramal : new int[] {Playa.ramal(jdbc, e.tanque), Playa.ramal(jdbc, e.tanque)}) {
            respuestas.add(hilos.submit(() -> {
                salida.await();
                return mvc.perform(post("/api/v1/islas/" + e.isla + "/surtidores/" + surtidor + "/mangueras")
                                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                                .content("{\"ramalId\":" + ramal + "}"))
                        .andReturn().getResponse().getStatus();
            }));
        }
        salida.countDown();
        List<Integer> estados = new ArrayList<>();
        for (Future<Integer> respuesta : respuestas) {
            estados.add(respuesta.get());
        }
        hilos.shutdown();
        assertThat(estados).containsExactly(201, 201);
        assertThat(jdbc.queryForList("SELECT numero FROM manguera WHERE surtidor_id = ? ORDER BY numero", Short.class,
                surtidor)).containsExactly((short) 1, (short) 2, (short) 3);
    }
}
