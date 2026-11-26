package pe.edu.tecsup.grifo.central;

import java.time.OffsetDateTime;
import java.util.HashMap;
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
        // Lo ejecutado y aún sin confirmar está en la base (orden_del_centro): sobrevive a un reinicio.
        List<Confirmacion> confirmaciones = jdbc.query("SELECT id, resultado FROM orden_del_centro"
                + " WHERE confirmada_en IS NULL ORDER BY id",
                (rs, n) -> new Confirmacion(rs.getLong("id"), rs.getString("resultado")));
        Integer serie = celda.serie().isPresent() ? celda.serie().getAsInt() : null;
        Respuesta respuesta = cliente.latir(new Latido(ClienteCentral.VERSION, version,
                jdbc.queryForObject("SELECT max(fecha_hora) FROM venta", OffsetDateTime.class),
                jdbc.queryForObject("SELECT count(*) FROM evento_salida WHERE enviado_en IS NULL", Integer.class),
                estacion.estaBloqueada(), serie, confirmaciones));
        for (Confirmacion confirmada : confirmaciones) {
            jdbc.update("UPDATE orden_del_centro SET confirmada_en = now() WHERE id = ?", confirmada.orden());
        }
        if (respuesta == null) {
            return false;
        }
        avisarSiLaSerieNoCoincide(serie, respuesta);
        boolean ejecuto = false;
        for (Orden orden : respuesta.ordenes()) {
            List<String> conocida = jdbc.queryForList("SELECT tipo FROM orden_del_centro WHERE id = ?", String.class,
                    orden.id());
            if (!conocida.isEmpty() && conocida.getFirst().equals(orden.tipo())) {
                // Ya se ejecutó: no se repite. Si el centro la entrega otra vez es que no le consta: se vuelve a confirmar.
                // (salvo que se haya confirmado en este mismo envío: el centro armó su respuesta con lo que ya tenía)
                boolean recienConfirmada = confirmaciones.stream().anyMatch(c -> c.orden() == orden.id());
                if (!recienConfirmada && jdbc.update("UPDATE orden_del_centro SET confirmada_en = NULL WHERE id = ?"
                        + " AND confirmada_en IS NOT NULL", orden.id()) > 0) {
                    log.warn("El centro volvió a entregar la orden {} ya confirmada: se confirma de nuevo", orden.id());
                    ejecuto = true;
                }
                continue;
            }
            if (!conocida.isEmpty()) {
                // mismo número y otro tipo: el centro se restauró y reutilizó el id. Es una orden nueva.
                log.warn("La orden {} del centro ahora es {} (antes {}): se trata como nueva", orden.id(), orden.tipo(),
                        conocida.getFirst());
                jdbc.update("DELETE FROM orden_del_centro WHERE id = ?", orden.id());
            }
            String resultado = ejecutar(estacion.getId(), orden);
            if (resultado != null) {
                jdbc.update("INSERT INTO orden_del_centro (id, tipo, resultado) VALUES (?, ?, ?) ON CONFLICT DO NOTHING",
                        orden.id(), orden.tipo() == null ? "" : recortar(orden.tipo(), 30), resultado);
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
                return recortar("NO_SOPORTADA: " + orden.tipo(), LARGO_DEL_RESULTADO);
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
            return recortar("ERROR: " + e.getMessage(), LARGO_DEL_RESULTADO);
        }
    }

    private static String recortar(String texto, int maximo) {
        return texto.length() > maximo ? texto.substring(0, maximo) : texto;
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
