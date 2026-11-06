package pe.edu.tecsup.grifo.credito;

import java.time.LocalDate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import pe.edu.tecsup.grifo.comun.Fechas;

/**
 * Revisa cada hora (y al arrancar) si toca el corte mensual de crédito. El corte corre una vez por mes,
 * desde el día 2. Se apaga con grifo.credito.corte.activo=false (las pruebas lo llaman a mano).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "grifo.credito.corte.activo", havingValue = "true", matchIfMissing = true)
public class CorteMensualDeCredito {

    private final LineaCreditoService lineas;

    public CorteMensualDeCredito(LineaCreditoService lineas) {
        this.lineas = lineas;
    }

    @Scheduled(fixedDelayString = "${grifo.credito.corte.intervalo:PT1H}", initialDelayString = "PT1M")
    void revisar() {
        lineas.ejecutarCorte(LocalDate.now(Fechas.ZONA));
    }
}
