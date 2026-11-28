package pe.edu.tecsup.grifo.precios.fuentes;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import pe.edu.tecsup.grifo.precios.precio.ServicioDePrecios;
import pe.edu.tecsup.grifo.precios.salida.Notificador;

/**
 * Tareas programadas. Solo existen con {@code grifo.precios.programacion.activa=true} (las pruebas lo apagan).
 * Ninguna deja escapar una excepción: una pasada fallida se reintenta en la siguiente.
 *
 * <p>app-a y app-b programan las dos; cada pasada la corre solo la que toma el candado de la tarea (CandadoDeTareas).
 * {@code lockAtLeastFor} (unas tres cuartas partes del intervalo) evita que la otra máquina repita la pasada en la misma
 * vuelta; {@code lockAtMostFor} es lo más que se espera si la máquina que la tenía se cae a mitad.
 */
@Component
@ConditionalOnProperty(name = "grifo.precios.programacion.activa", havingValue = "true")
public class Programacion {

    private static final Logger log = LoggerFactory.getLogger(Programacion.class);

    private final RevisionDeLista revision;
    private final RecolectorSenales senales;
    private final ServicioDePrecios precios;
    private final Notificador notificador;

    public Programacion(RevisionDeLista revision, RecolectorSenales senales, ServicioDePrecios precios,
            Notificador notificador) {
        this.revision = revision;
        this.senales = senales;
        this.precios = precios;
        this.notificador = notificador;
    }

    /** Cada 30 min (y poco después de arrancar): lista nueva → cálculo. También completa una lista a medias. */
    @Scheduled(initialDelayString = "${grifo.precios.programacion.espera-inicial:PT5S}", fixedDelayString = "PT30M")
    @SchedulerLock(name = "revisarLista", lockAtMostFor = "PT25M", lockAtLeastFor = "PT20M")
    public void revisarLista() {
        try {
            revision.revisar();
        } catch (RuntimeException e) {
            log.error("Falló la revisión de la lista de Petroperú", e);
        }
    }

    /** Cada 30 s: publica lo aprobado cuya vigencia ya llegó. */
    @Scheduled(initialDelayString = "PT10S", fixedDelayString = "PT30S")
    @SchedulerLock(name = "publicar", lockAtMostFor = "PT2M", lockAtLeastFor = "PT20S")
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

    /** Cada 5 s: avisa a la API de lo publicado (y reintenta lo que no recibió). */
    @Scheduled(initialDelayString = "PT5S", fixedDelayString = "PT5S")
    @SchedulerLock(name = "notificar", lockAtMostFor = "PT2M", lockAtLeastFor = "PT3S")
    public void notificar() {
        try {
            notificador.enviarPendientes();
        } catch (RuntimeException e) {
            log.error("Falló el aviso a la API", e);
        }
    }

    @Scheduled(initialDelayString = "PT15S", fixedDelayString = "PT2H")
    @SchedulerLock(name = "tipoDeCambio", lockAtMostFor = "PT1H45M", lockAtLeastFor = "PT1H30M")
    public void tipoDeCambio() {
        senales.tipoDeCambio();
    }

    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "PT30M")
    @SchedulerLock(name = "petroleo", lockAtMostFor = "PT25M", lockAtLeastFor = "PT20M")
    public void petroleo() {
        senales.petroleo();
    }
}
