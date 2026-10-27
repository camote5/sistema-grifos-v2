package pe.edu.tecsup.grifo.aviso;

import java.io.IOException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.terminal.EventosDeActivacion;
import pe.edu.tecsup.grifo.terminal.EventosDeIngreso;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;

/**
 * Avisos en vivo con Server-Sent Events (docs/v2/backend.md, 4.2): el administrador se entera al
 * instante de cada ingreso que espera aprobación, y la terminal del operador, de la respuesta.
 * Nadie consulta a la API cada pocos segundos.
 *
 * El navegador no tiene el token (lo guarda el panel), así que se conecta con un ticket de un
 * solo uso que vence en 60 segundos y que el panel pide con el token. Las conexiones viven en la
 * memoria de esta instancia de la API: con varias instancias haría falta un intermediario.
 */
@Component
@EnableScheduling
public class AvisosEnVivo {

    static final Duration VIGENCIA_TICKET = Duration.ofSeconds(60);
    static final Duration DURACION_CONEXION = Duration.ofMinutes(30);

    /** Quién se conecta con un ticket: el usuario, su rol y su sesión de terminal (si tiene). */
    public record Suscriptor(Integer usuarioId, String rol, Long sesionId, Instant vence) {
    }

    /** Lo que recibe el administrador cuando se resuelve un ingreso, y el operador con su respuesta. */
    public record Resolucion(Long sesionId, String estado, String motivo) {
    }

    private final Map<String, Suscriptor> tickets = new ConcurrentHashMap<>();
    private final Set<SseEmitter> administradores = ConcurrentHashMap.newKeySet();
    private final Map<Long, Set<SseEmitter>> operadores = new ConcurrentHashMap<>();
    private final SecureRandom azar = new SecureRandom();

    public String emitirTicket(Sesion sesion) {
        Instant ahora = Instant.now();
        tickets.values().removeIf(t -> t.vence().isBefore(ahora));
        byte[] bytes = new byte[24];
        azar.nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tickets.put(ticket, new Suscriptor(sesion.usuarioId(), sesion.rol(), sesion.sesionId(),
                ahora.plus(VIGENCIA_TICKET)));
        return ticket;
    }

    /** Un ticket sirve una sola vez; null si no existe o venció. */
    public Suscriptor canjear(String ticket) {
        Suscriptor s = ticket == null ? null : tickets.remove(ticket);
        return s != null && s.vence().isAfter(Instant.now()) ? s : null;
    }

    public SseEmitter suscribirAdministrador() {
        return registrar(administradores);
    }

    public SseEmitter suscribirOperador(Long sesionId) {
        return registrar(operadores.computeIfAbsent(sesionId, id -> ConcurrentHashMap.newKeySet()));
    }

    /** Envía un evento; si la conexión se cortó, la descarta. */
    public void enviar(SseEmitter conexion, String evento, Object datos) {
        try {
            conexion.send(SseEmitter.event().name(evento).data(datos));
        } catch (IOException | IllegalStateException e) {
            conexion.complete();
        }
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alSolicitar(EventosDeIngreso.Solicitado evento) {
        administradores.forEach(c -> enviar(c, "solicitud", evento.solicitud()));
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alResolver(EventosDeIngreso.Resuelto evento) {
        Resolucion resolucion = new Resolucion(evento.sesionId(), evento.estado(), evento.motivo());
        administradores.forEach(c -> enviar(c, "resuelta", resolucion));
        String nombre = SesionTerminal.APROBADA.equals(evento.estado()) ? "aprobada" : "rechazada";
        operadores.getOrDefault(evento.sesionId(), Set.of()).forEach(c -> enviar(c, nombre, resolucion));
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alSolicitarActivacion(EventosDeActivacion.Solicitada evento) {
        administradores.forEach(c -> enviar(c, "activacion", evento.solicitud()));
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alResolverActivacion(EventosDeActivacion.Resuelta evento) {
        administradores.forEach(c -> enviar(c, "activacion-resuelta", Map.of("id", evento.solicitudId())));
    }

    /** Un comentario cada 25 segundos mantiene viva la conexión a través de nginx. */
    @Scheduled(fixedRate = 25_000)
    void latido() {
        administradores.forEach(this::latir);
        operadores.values().forEach(conexiones -> conexiones.forEach(this::latir));
        operadores.values().removeIf(Set::isEmpty);
    }

    private void latir(SseEmitter conexion) {
        try {
            conexion.send(SseEmitter.event().comment("latido"));
        } catch (IOException | IllegalStateException e) {
            conexion.complete();
        }
    }

    private SseEmitter registrar(Set<SseEmitter> grupo) {
        SseEmitter conexion = new SseEmitter(DURACION_CONEXION.toMillis());
        grupo.add(conexion);
        conexion.onCompletion(() -> grupo.remove(conexion));
        conexion.onTimeout(() -> grupo.remove(conexion));
        conexion.onError(e -> grupo.remove(conexion));
        return conexion;
    }
}
