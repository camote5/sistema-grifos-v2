package pe.edu.tecsup.grifo.facturacion;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Tarea que recorre la cola de comprobantes cada pocos segundos. Se apaga con
 * grifo.facturacion.cola.activa=false (las pruebas lo hacen para controlar cuándo se envía).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "grifo.facturacion.cola.activa", havingValue = "true", matchIfMissing = true)
public class ColaDeComprobantes {

    private final EmisorComprobantes emisor;

    public ColaDeComprobantes(EmisorComprobantes emisor) {
        this.emisor = emisor;
    }

    @Scheduled(fixedDelayString = "${grifo.facturacion.cola.intervalo:PT10S}",
            initialDelayString = "${grifo.facturacion.cola.intervalo:PT10S}")
    void procesar() {
        emisor.procesarCola();
    }
}
