package pe.edu.tecsup.grifo.jornada;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * Concurrencia de la sesión única y del cierre automático (4.14), con commits reales. Criterios:
 * 1. Dos ingresos a la vez de la misma cuenta: entra uno y el otro recibe el 403 de sesión doble.
 * 2. El cierre automático no espera a una cuenta que está entrando: la salta y cierra las demás.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ConcurrenciaDeJornadaTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JornadaService servicio;
    @Autowired
    private PlatformTransactionManager transacciones;

    private Escenario e;

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder, "c", false);
        jdbc.update("UPDATE usuario SET pin_hash = ? WHERE id = ?", passwordEncoder.encode("2580"), e.operador);
    }

    @AfterEach
    void limpiar() {
        e.limpiar(jdbc);
    }

    @Test
    void dosIngresosALaVezDeLaMismaCuentaDanUnoYUnRechazo() throws Exception {
        String cuerpo = "{\"terminal\":\"credencial-terminal-de-playa-c\",\"usuarioId\":" + e.operador + ",\"pin\":\"2580\"}";
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            for (int ronda = 0; ronda < 5; ronda++) {
                CountDownLatch salida = new CountDownLatch(1);
                List<Future<Integer>> ingresos = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    ingresos.add(hilos.submit(() -> {
                        salida.await();
                        return mvc.perform(post("/api/v1/auth/login-pin").contentType(MediaType.APPLICATION_JSON)
                                .content(cuerpo)).andReturn().getResponse().getStatus();
                    }));
                }
                salida.countDown();
                List<Integer> estados = List.of(ingresos.get(0).get(20, TimeUnit.SECONDS),
                        ingresos.get(1).get(20, TimeUnit.SECONDS));
                assertThat(estados).containsExactlyInAnyOrder(200, 403);
                jdbc.update("UPDATE sesion_terminal SET fin = now(), motivo_fin = 'SALIDA' WHERE usuario_id = ? "
                        + "AND fin IS NULL", e.operador);
            }
        } finally {
            hilos.shutdownNow();
        }
    }

    @Test
    void elCierreAutomaticoSaltaUnaCuentaQueEstaEntrando() throws Exception {
        int rosa = trabajador(e.operador);
        int luis = trabajador(e.otroOperador);
        OffsetDateTime antes = Fechas.ahora().minusDays(2);
        int deRosa = olvidada(rosa, e.operador, antes);
        int deLuis = olvidada(luis, e.otroOperador, antes);

        // Un ingreso de Rosa en curso tiene bloqueada su cuenta.
        CountDownLatch bloqueada = new CountDownLatch(1);
        CountDownLatch soltar = new CountDownLatch(1);
        ExecutorService hilo = Executors.newSingleThreadExecutor();
        try {
            Future<?> ingreso = hilo.submit(() -> new TransactionTemplate(transacciones).executeWithoutResult(t -> {
                jdbc.queryForList("SELECT id FROM usuario WHERE id = ? FOR UPDATE", e.operador);
                bloqueada.countDown();
                try {
                    soltar.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(bloqueada.await(10, TimeUnit.SECONDS)).isTrue();

            long inicio = System.nanoTime();
            servicio.cerrarOlvidadas(Fechas.ahora());
            assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(5));
            assertThat(estado(deLuis)).isEqualTo("CERRADA");
            assertThat(estado(deRosa)).isEqualTo("ABIERTA");

            soltar.countDown();
            ingreso.get(10, TimeUnit.SECONDS);
            servicio.cerrarOlvidadas(Fechas.ahora());
            assertThat(estado(deRosa)).isEqualTo("CERRADA");
        } finally {
            soltar.countDown();
            hilo.shutdownNow();
        }
    }

    private int trabajador(int usuario) {
        return jdbc.queryForObject("SELECT trabajador_id FROM usuario WHERE id = ?", Integer.class, usuario);
    }

    /** Una jornada no programada de hace 2 días, con su sesión cerrada: ya debe cerrarse sola. */
    private int olvidada(int trabajador, int usuario, OffsetDateTime entrada) {
        int jornada = jdbc.queryForObject("""
                INSERT INTO asistencia (trabajador_id, fecha, turno_id, hora_entrada, programada, estado)
                VALUES (?, ?, 1, ?, false, 'ABIERTA') RETURNING id""", Integer.class, trabajador,
                entrada.atZoneSameInstant(Fechas.ZONA).toLocalDate(), entrada);
        jdbc.update("INSERT INTO sesion_terminal (usuario_id, terminal_id, inicio, fin, motivo_fin, estado, asistencia_id) "
                + "VALUES (?, ?, ?, ?, 'SALIDA', 'APROBADA', ?)", usuario, e.terminal, entrada, entrada.plusHours(1), jornada);
        return jornada;
    }

    private String estado(int jornada) {
        return jdbc.queryForObject("SELECT estado FROM asistencia WHERE id = ?", String.class, jornada);
    }
}
