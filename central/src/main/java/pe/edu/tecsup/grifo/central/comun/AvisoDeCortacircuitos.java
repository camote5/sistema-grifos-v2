package pe.edu.tecsup.grifo.central.comun;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.core.registry.EntryAddedEvent;
import io.github.resilience4j.core.registry.EntryRemovedEvent;
import io.github.resilience4j.core.registry.EntryReplacedEvent;
import io.github.resilience4j.core.registry.RegistryEventConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Una línea en el log cada vez que un cortacircuito cambia de estado (docs/v2/backend.md 4.25): se sabe cuándo se dejó
 * de llamar a un destino y cuándo volvió, sin una línea por cada llamada que no se intentó.
 */
@Component
public class AvisoDeCortacircuitos implements RegistryEventConsumer<CircuitBreaker> {

    private static final Logger log = LoggerFactory.getLogger(AvisoDeCortacircuitos.class);

    @Override
    public void onEntryAddedEvent(EntryAddedEvent<CircuitBreaker> alta) {
        alta.getAddedEntry().getEventPublisher().onStateTransition(cambio -> {
            String destino = cambio.getCircuitBreakerName();
            switch (cambio.getStateTransition().getToState()) {
                case OPEN, FORCED_OPEN -> log.warn("Cortacircuito «{}» ABIERTO: no se le llama hasta que vuelva a responder"
                        + " (se usa el respaldo)", destino);
                case HALF_OPEN -> log.info("Cortacircuito «{}» medio abierto: se prueba si ya responde", destino);
                case CLOSED -> log.info("Cortacircuito «{}» cerrado: el destino volvió a responder", destino);
                default -> log.info("Cortacircuito «{}»: {}", destino, cambio.getStateTransition());
            }
        });
    }

    @Override
    public void onEntryRemovedEvent(EntryRemovedEvent<CircuitBreaker> baja) {
        // no hay nada que soltar: el cortacircuito se va con sus oyentes
    }

    @Override
    public void onEntryReplacedEvent(EntryReplacedEvent<CircuitBreaker> cambio) {
        // la configuración no se reemplaza en caliente
    }
}
