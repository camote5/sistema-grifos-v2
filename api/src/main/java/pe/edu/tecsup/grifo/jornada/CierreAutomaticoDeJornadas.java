package pe.edu.tecsup.grifo.jornada;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import pe.edu.tecsup.grifo.comun.Fechas;

/**
 * Cierra cada minuto las jornadas olvidadas como SIN_CIERRE (4.14). Se apaga con
 * grifo.jornadas.cierre.activo=false (las pruebas lo llaman a mano).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "grifo.jornadas.cierre.activo", havingValue = "true", matchIfMissing = true)
public class CierreAutomaticoDeJornadas {

    private final JornadaService jornadas;

    public CierreAutomaticoDeJornadas(JornadaService jornadas) {
        this.jornadas = jornadas;
    }

    @Scheduled(fixedDelayString = "${grifo.jornadas.cierre.intervalo:PT1M}",
            initialDelayString = "${grifo.jornadas.cierre.intervalo:PT1M}")
    void cerrar() {
        jornadas.cerrarOlvidadas(Fechas.ahora());
    }
}
