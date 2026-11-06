package pe.edu.tecsup.grifo.credito;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.tecsup.grifo.cliente.ClienteService;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteActualizacion;

/**
 * Quien cambia la fila del cliente mientras una venta a crédito la tiene bloqueada espera y sigue con el
 * saldo que dejó la venta, no con el que leyó antes. Transacciones reales; borra lo suyo.
 */
@SpringBootTest
class BloqueoDeClienteTest {

    private static final LocalDate FEBRERO = LocalDate.of(2031, 2, 1);
    private static final LocalDate MARZO = LocalDate.of(2031, 3, 1);

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transacciones;
    @Autowired
    private LineaCreditoService lineas;
    @Autowired
    private ClienteService clientes;

    private int cliente;

    @BeforeEach
    void preparar() {
        cliente = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito, saldo_pendiente) VALUES "
                + "('20609876541', 'Taxis Bloqueo S.A.C.', 1000, 300) RETURNING id", Integer.class);
        jdbc.update("INSERT INTO movimiento_credito (cliente_id, periodo, tipo, monto, fecha) "
                + "VALUES (?, ?, 'CONSUMO', 300, now())", cliente, FEBRERO);
    }

    @AfterEach
    void limpiar() {
        jdbc.update("DELETE FROM movimiento_credito WHERE cliente_id = ?", cliente);
        jdbc.update("DELETE FROM historial_linea_credito WHERE cliente_id = ?", cliente);
        jdbc.update("DELETE FROM corte_credito WHERE mes = ?", MARZO);
        jdbc.update("DELETE FROM cliente WHERE id = ?", cliente);
    }

    /**
     * Una venta de S/ 50 a crédito tiene la fila del cliente bloqueada; {@code accion} corre en otro hilo
     * y, cuando ya espera ese bloqueo, la venta confirma.
     */
    private void conVentaEnCurso(Runnable accion) throws Exception {
        CountDownLatch bloqueada = new CountDownLatch(1);
        CountDownLatch soltar = new CountDownLatch(1);
        ExecutorService hilos = Executors.newFixedThreadPool(2);
        try {
            Future<?> venta = hilos.submit(() -> new TransactionTemplate(transacciones).executeWithoutResult(s -> {
                jdbc.queryForObject("SELECT id FROM cliente WHERE id = ? FOR UPDATE", Integer.class, cliente);
                jdbc.update("UPDATE cliente SET saldo_pendiente = saldo_pendiente + 50 WHERE id = ?", cliente);
                jdbc.update("INSERT INTO movimiento_credito (cliente_id, periodo, tipo, monto, fecha) "
                        + "VALUES (?, ?, 'CONSUMO', 50, now())", cliente, MARZO);
                bloqueada.countDown();
                try {
                    soltar.await(10, SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }));
            assertThat(bloqueada.await(10, SECONDS)).isTrue();
            Future<?> otra = hilos.submit(accion);
            esperarQueAlguienEspereElBloqueo();
            soltar.countDown();
            venta.get(10, SECONDS);
            otra.get(10, SECONDS);
        } finally {
            soltar.countDown();
            hilos.shutdownNow();
        }
    }

    private void esperarQueAlguienEspereElBloqueo() throws InterruptedException {
        long hasta = System.nanoTime() + SECONDS.toNanos(10);
        while (jdbc.queryForObject("SELECT count(*) FROM pg_stat_activity WHERE datname = current_database() "
                + "AND wait_event_type = 'Lock'", Long.class) == 0) {
            assertThat(System.nanoTime()).as("nadie esperó el bloqueo del cliente").isLessThan(hasta);
            Thread.sleep(20);
        }
    }

    private BigDecimal saldo() {
        return jdbc.queryForObject("SELECT saldo_pendiente FROM cliente WHERE id = ?", BigDecimal.class, cliente);
    }

    @Test
    void elCorteNoPisaElSaldoDeUnaVentaEnCurso() throws Exception {
        conVentaEnCurso(() -> lineas.ejecutarCorte(LocalDate.of(2031, 3, 2)));
        assertThat(saldo()).isEqualByComparingTo("350.00");
        assertThat(jdbc.queryForObject("SELECT estado_linea FROM cliente WHERE id = ?", String.class, cliente))
                .isEqualTo("SUSPENDIDA");
    }

    @Test
    void editarLaFichaNoPisaElSaldoDeUnaVentaEnCurso() throws Exception {
        conVentaEnCurso(() -> clientes.actualizar(cliente, new ClienteActualizacion("Taxis Bloqueo S.A.C.", null,
                "999888777", null, new BigDecimal("1000"), true), null));
        assertThat(saldo()).isEqualByComparingTo("350.00");
        assertThat(jdbc.queryForObject("SELECT telefono FROM cliente WHERE id = ?", String.class, cliente))
                .isEqualTo("999888777");
    }
}
