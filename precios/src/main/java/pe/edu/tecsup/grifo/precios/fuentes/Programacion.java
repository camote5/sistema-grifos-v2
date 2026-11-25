package pe.edu.tecsup.grifo.precios.fuentes;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pe.edu.tecsup.grifo.precios.precio.ServicioDePrecios;

/**
 * Tareas programadas. Solo existen con {@code grifo.precios.programacion.activa=true} (las pruebas lo apagan).
 * Ninguna deja escapar una excepción: una pasada fallida se reintenta en la siguiente.
 */
@Component
@ConditionalOnProperty(name = "grifo.precios.programacion.activa", havingValue = "true")
public class Programacion {

    private static final Logger log = LoggerFactory.getLogger(Programacion.class);

    private final RecolectorPetroperu petroperu;
    private final RecolectorSenales senales;
    private final ServicioDePrecios precios;

    public Programacion(RecolectorPetroperu petroperu, RecolectorSenales senales, ServicioDePrecios precios) {
        this.petroperu = petroperu;
        this.senales = senales;
        this.precios = precios;
    }

    /** Cada 30 min (y poco después de arrancar): lista nueva → cálculo. También completa una lista a medias. */
    @Scheduled(initialDelayString = "${grifo.precios.programacion.espera-inicial:PT5S}", fixedDelayString = "PT30M")
    public void revisarLista() {
        try {
            ResultadoRevision r = petroperu.revisar();
            if (r.revision() == Revision.NUEVA) {
                precios.calcularLista(r.listaId());
            }
            precios.calcularUltimaLista();
        } catch (RuntimeException e) {
            log.error("Falló la revisión de la lista de Petroperú", e);
        }
    }

    /** Cada 30 s: publica lo aprobado cuya vigencia ya llegó. */
    @Scheduled(initialDelayString = "PT10S", fixedDelayString = "PT30S")
    public void publicar() {
        try {
            int n = precios.publicarPendientes(pe.edu.tecsup.grifo.precios.comun.Fechas.ahora());
            if (n > 0) {
                log.info("{} precios publicados", n);
            }
        } catch (RuntimeException e) {
            log.error("Falló la publicación de precios", e);
        }
    }

    @Scheduled(initialDelayString = "PT15S", fixedDelayString = "PT2H")
    public void tipoDeCambio() {
        senales.tipoDeCambio();
    }

    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "PT30M")
    public void petroleo() {
        senales.petroleo();
    }
}
