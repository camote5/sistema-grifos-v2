package pe.edu.tecsup.grifo.precios.comun;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.core.SimpleLock;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import pe.edu.tecsup.grifo.precios.fuentes.Programacion;

/**
 * Con app-a y app-b programando a la vez, cada tarea corre en una sola: la que toma el candado en la base. Aquí se
 * prueba el candado contra la base real y que ninguna tarea programada quede sin él.
 */
@SpringBootTest
class CandadoDeTareasTest {

    @Autowired LockProvider candados;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void sinCandados() {
        jdbc.execute("DELETE FROM shedlock");
    }

    private static LockConfiguration tarea(String nombre) {
        return new LockConfiguration(Instant.now(), nombre, Duration.ofMinutes(1), Duration.ZERO);
    }

    @Test
    void mientras_una_maquina_tiene_la_tarea_la_otra_no_la_toma() {
        Optional<SimpleLock> primera = candados.lock(tarea("publicar"));
        assertThat(primera).isPresent();
        assertThat(candados.lock(tarea("publicar"))).isEmpty();
        // otra tarea no espera a esta
        Optional<SimpleLock> otra = candados.lock(tarea("notificar"));
        assertThat(otra).isPresent();

        primera.get().unlock();
        otra.get().unlock();
        Optional<SimpleLock> despues = candados.lock(tarea("publicar"));
        assertThat(despues).isPresent();
        despues.get().unlock();
    }

    @Test
    void un_candado_vencido_se_puede_volver_a_tomar() {
        // la máquina que lo tenía se cayó sin soltarlo: vence a los lockAtMostFor
        jdbc.update("INSERT INTO shedlock (name, lock_until, locked_at, locked_by)"
                + " VALUES ('revisarLista', now() - interval '1 second', now() - interval '10 minutes', 'app-a')");
        Optional<SimpleLock> tomado = candados.lock(tarea("revisarLista"));
        assertThat(tomado).isPresent();
        tomado.get().unlock();
    }

    @Test
    void toda_tarea_programada_lleva_su_candado_con_nombre_propio() {
        List<String> nombres = new ArrayList<>();
        for (Method m : Programacion.class.getDeclaredMethods()) {
            if (m.isAnnotationPresent(Scheduled.class)) {
                SchedulerLock candado = m.getAnnotation(SchedulerLock.class);
                assertThat(candado).as("candado de %s", m.getName()).isNotNull();
                assertThat(candado.lockAtMostFor()).as("vencimiento de %s", m.getName()).isNotBlank();
                nombres.add(candado.name());
            }
        }
        assertThat(nombres).hasSize(5).doesNotHaveDuplicates();
    }
}
