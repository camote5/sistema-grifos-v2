package pe.edu.tecsup.grifo.tanque;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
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
import org.springframework.jdbc.core.JdbcTemplate;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.tanque.dto.TanqueDtos.TanqueActualizacion;

/** Dos tanques del mismo combustible que agregan ramales a la vez no repiten códigos (con commits reales). */
@SpringBootTest
class RamalesConcurrentesTest {

    private static final int HILOS = 8;

    @Autowired
    private TanqueService servicio;
    @Autowired
    private JdbcTemplate jdbc;

    private int producto;
    private int admin;
    private final List<Integer> tanques = new ArrayList<>();

    @BeforeEach
    void preparar() {
        admin = jdbc.queryForObject("INSERT INTO usuario (username, password_hash, rol_id) "
                + "SELECT 'conc.ramal', 'x', id FROM rol WHERE codigo = 'ADMIN' RETURNING id", Integer.class);
        producto = jdbc.queryForObject("INSERT INTO producto (codigo, nombre, tipo, unidad, letra_ramal) "
                + "VALUES ('CR-K', 'Kerosene', 'COMBUSTIBLE', 'GAL', 'K') RETURNING id", Integer.class);
        for (String codigo : new String[] {"CR-1", "CR-2"}) {
            tanques.add(jdbc.queryForObject("INSERT INTO tanque (estacion_id, codigo, producto_id, capacidad_gal, "
                    + "nivel_minimo_gal, nivel_critico_gal) VALUES (?, ?, ?, 10000, 1500, 500) RETURNING id",
                    Integer.class, Acceso.E01, codigo, producto));
        }
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM historial_configuracion WHERE usuario_id = ?", admin);
        jdbc.update("DELETE FROM ramal WHERE tanque_id IN (?, ?)", tanques.get(0), tanques.get(1));
        jdbc.update("DELETE FROM tanque WHERE id IN (?, ?)", tanques.get(0), tanques.get(1));
        jdbc.update("DELETE FROM producto WHERE id = ?", producto);
        jdbc.update("DELETE FROM usuario WHERE id = ?", admin);
    }

    @Test
    void ramalesSimultaneosNoRepitenCodigo() throws Exception {
        CountDownLatch salida = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(HILOS);
        List<Future<?>> tareas = new ArrayList<>();
        for (int i = 0; i < HILOS; i++) {
            int tanque = tanques.get(i % 2);
            int cantidad = 1 + i / 2;
            tareas.add(hilos.submit(() -> {
                salida.await();
                return servicio.actualizar(tanque, new TanqueActualizacion(null, null, null, new BigDecimal("1500"),
                        new BigDecimal("500"), true, (short) cantidad), admin);
            }));
        }
        salida.countDown();
        for (Future<?> tarea : tareas) {
            try {
                tarea.get();
            } catch (Exception error) {
                // Bajar la cantidad se rechaza: entre hilos del mismo tanque, alguno llega tarde.
            }
        }
        hilos.shutdown();

        List<String> codigos = jdbc.queryForList("SELECT codigo FROM ramal WHERE tanque_id IN (?, ?)", String.class,
                tanques.get(0), tanques.get(1));
        assertThat(codigos).hasSize(8).doesNotHaveDuplicates();
        assertThat(codigos).containsExactlyInAnyOrder("K-R-1", "K-R-2", "K-R-3", "K-R-4", "K-R-5", "K-R-6", "K-R-7",
                "K-R-8");
    }
}
