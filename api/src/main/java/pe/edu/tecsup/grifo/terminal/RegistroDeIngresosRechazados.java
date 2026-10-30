package pe.edu.tecsup.grifo.terminal;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Guarda los ingresos rechazados por sesión doble (anomalía de 4.14). El ingreso termina en error y
 * su transacción se deshace, así que el registro se escribe después, en una transacción propia.
 */
@Component
class RegistroDeIngresosRechazados {

    private static final Logger LOG = LoggerFactory.getLogger(RegistroDeIngresosRechazados.class);

    private final JdbcTemplate jdbc;
    private final TransactionTemplate propia;

    RegistroDeIngresosRechazados(JdbcTemplate jdbc, PlatformTransactionManager transacciones) {
        this.jdbc = jdbc;
        this.propia = new TransactionTemplate(transacciones);
        this.propia.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    void registrar(Integer usuarioId, Integer terminalId, String motivo) {
        Runnable guardar = () -> {
            try {
                propia.executeWithoutResult(estado -> jdbc.update(
                        "INSERT INTO ingreso_rechazado (usuario_id, terminal_id, motivo) VALUES (?, ?, ?)",
                        usuarioId, terminalId, motivo));
            } catch (DataAccessException e) {
                // Que no se pueda registrar la anomalía no cambia la respuesta: el ingreso ya se rechazó.
                LOG.warn("No se registró el ingreso rechazado del usuario {}: {}", usuarioId, e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int estado) {
                    guardar.run();
                }
            });
        } else {
            guardar.run();
        }
    }
}
