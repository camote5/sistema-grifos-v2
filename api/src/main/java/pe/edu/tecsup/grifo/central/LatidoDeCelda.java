package pe.edu.tecsup.grifo.central;

import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import pe.edu.tecsup.grifo.central.ClienteCentral.Confirmacion;
import pe.edu.tecsup.grifo.central.ClienteCentral.Latido;
import pe.edu.tecsup.grifo.central.ClienteCentral.Orden;
import pe.edu.tecsup.grifo.central.ClienteCentral.Respuesta;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.estacion.ModoCelda;

/**
 * El latido de la celda (docs/v2/backend.md 4.20): cada 30 s le dice al centro cómo está y recibe las órdenes del
 * dueño (bloquear o desbloquear la sede). Las ejecuta y las confirma en el acto con un segundo envío. Si el centro
 * no responde no pasa nada: la sede sigue trabajando y lo intenta en el siguiente latido.
 */
@Component
@EnableScheduling
public class LatidoDeCelda {

    private static final Logger log = LoggerFactory.getLogger(LatidoDeCelda.class);
    static final String BLOQUEAR = "BLOQUEAR";
    static final String DESBLOQUEAR = "DESBLOQUEAR";
    private static final int LARGO_DEL_RESULTADO = 200;
    static final int INTENTOS = 5;

    private final ClienteCentral cliente;
    private final ModoCelda celda;
    private final EstacionRepository estaciones;
    private final EstacionService servicio;
    private final DuenoDelCentro duenos;
    private final JdbcTemplate jdbc;
    private final String version;
    /**
     * Las órdenes ya ejecutadas cuya confirmación todavía no le llegó al centro. Si el centro las vuelve a entregar no
     * se ejecutan otra vez. Vive en memoria: tras un reinicio una orden sin confirmar se repetiría, y repetir un
     * bloqueo o un desbloqueo deja la sede igual.
     */
    private final Map<Long, Confirmacion> porConfirmar = new LinkedHashMap<>();
    /** Cuántas veces falló cada orden al ejecutarse: se reintenta en cada latido y al quinto fallo se confirma el error. */
    private final Map<Long, Integer> fallos = new HashMap<>();
    private boolean centroCaido;
    private Integer serieAvisada;

    @Autowired
    public LatidoDeCelda(ClienteCentral cliente, ModoCelda celda, EstacionRepository estaciones, EstacionService servicio,
            DuenoDelCentro duenos, JdbcTemplate jdbc, @Value("${grifo.version:}") String version) {
        this.cliente = cliente;
        this.celda = celda;
        this.estaciones = estaciones;
        this.servicio = servicio;
        this.duenos = duenos;
        this.jdbc = jdbc;
        this.version = version == null || version.isBlank() ? null : version.trim();
    }

    @Scheduled(fixedDelayString = "${grifo.central.latido.intervalo:PT30S}",
            initialDelayString = "${grifo.central.latido.espera-inicial:PT10S}")
    public synchronized void latir() {
        if (!cliente.activo() || !celda.activo()) {
            return;
        }
        try {
            if (unLatido()) {
                unLatido();   // confirma lo que se acaba de ejecutar, sin esperar 30 s
            }
            if (centroCaido) {
                log.info("El centro volvió a responder");
                centroCaido = false;
            }
        } catch (RestClientException e) {
            if (!centroCaido) {
                log.warn("El centro no respondió al latido (la sede sigue trabajando): {}", e.getMessage());
                centroCaido = true;
            }
        }
    }

    /** Envía un latido y ejecuta las órdenes nuevas que traiga la respuesta. Devuelve true si ejecutó alguna. */
    private boolean unLatido() {
        Estacion estacion = estaciones.findByCodigo(celda.codigo()).orElse(null);
        if (estacion == null) {
            return false;
        }
        List<Confirmacion> confirmaciones = List.copyOf(porConfirmar.values());
        Integer serie = celda.serie().isPresent() ? celda.serie().getAsInt() : null;
        Respuesta respuesta = cliente.latir(new Latido(ClienteCentral.VERSION, version,
                jdbc.queryForObject("SELECT max(fecha_hora) FROM venta", OffsetDateTime.class), null,
                estacion.estaBloqueada(), serie, confirmaciones));
        confirmaciones.forEach(c -> porConfirmar.remove(c.orden()));
        if (respuesta == null) {
            return false;
        }
        avisarSiLaSerieNoCoincide(serie, respuesta);
        boolean ejecuto = false;
        for (Orden orden : respuesta.ordenes()) {
            if (porConfirmar.containsKey(orden.id()) || confirmaciones.stream().anyMatch(c -> c.orden() == orden.id())) {
                continue;
            }
            String resultado = ejecutar(estacion.getId(), orden);
            if (resultado != null) {
                porConfirmar.put(orden.id(), new Confirmacion(orden.id(), resultado));
                fallos.remove(orden.id());
                ejecuto = true;
            }
        }
        return ejecuto;
    }

    /** El resultado para confirmar, o null si falló y todavía se va a reintentar. */
    private String ejecutar(Short estacionId, Orden orden) {
        try {
            if (BLOQUEAR.equals(orden.tipo())) {
                String motivo = orden.motivo() == null || orden.motivo().isBlank() ? "Bloqueo del dueño" : orden.motivo();
                servicio.cambiarBloqueo(estacionId, true, motivo, duenos.usuarioDe(orden.creadaPor()).getId());
            } else if (DESBLOQUEAR.equals(orden.tipo())) {
                servicio.cambiarBloqueo(estacionId, false, null, duenos.usuarioDe(orden.creadaPor()).getId());
            } else {
                log.warn("El centro envió una orden que esta versión no conoce: {} (orden {})", orden.tipo(), orden.id());
                return "NO_SOPORTADA: " + orden.tipo();
            }
            log.info("Orden {} del centro ejecutada: {} (de {})", orden.id(), orden.tipo(), orden.creadaPor());
            return "OK";
        } catch (RuntimeException e) {
            int veces = fallos.merge(orden.id(), 1, Integer::sum);
            log.error("No se pudo ejecutar la orden {} del centro ({}), intento {} de {}", orden.id(), orden.tipo(), veces,
                    INTENTOS, e);
            if (veces < INTENTOS) {
                return null;   // sin confirmar: el centro la vuelve a entregar en el siguiente latido
            }
            String texto = "ERROR: " + e.getMessage();
            return texto.length() > LARGO_DEL_RESULTADO ? texto.substring(0, LARGO_DEL_RESULTADO) : texto;
        }
    }

    /** El centro es quien reparte los números de serie: si esta celda usa otro, alguien configuró mal una de las dos. */
    private void avisarSiLaSerieNoCoincide(Integer serie, Respuesta respuesta) {
        Integer asignada = respuesta.sede() == null ? null : respuesta.sede().numeroSerie();
        if (asignada != null && serie != null && !asignada.equals(serie) && !Objects.equals(serieAvisada, asignada)) {
            log.error("El centro tiene asignada a esta sede la serie {} y GRIFO_SEDE_SERIE es {}: corrige el registro"
                    + " de la sede en el centro o la configuración de la celda", asignada, serie);
            serieAvisada = asignada;
        }
    }
}
