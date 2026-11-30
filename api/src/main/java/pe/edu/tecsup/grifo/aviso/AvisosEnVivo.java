package pe.edu.tecsup.grifo.aviso;

import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    /** Quién se conecta con un ticket: el usuario, su rol, su sesión de terminal y la estación de esa terminal. */
    public record Suscriptor(Integer usuarioId, String rol, Long sesionId, Short estacionId, Instant vence) {
    }

    /** De quién es la conexión de una terminal: para enviarle solo lo de su estación y su caja. */
    private record Terminal(Short estacionId, Integer usuarioId) {
    }

    /** Lo que recibe el administrador cuando se resuelve un ingreso, y el operador con su respuesta. */
    public record Resolucion(Long sesionId, String estado, String motivo) {
    }

    private final Map<String, Suscriptor> tickets = new ConcurrentHashMap<>();
    private final Set<SseEmitter> administradores = ConcurrentHashMap.newKeySet();
    private final Map<Long, Set<SseEmitter>> operadores = new ConcurrentHashMap<>();
    private final Map<SseEmitter, Terminal> terminales = new ConcurrentHashMap<>();
    private final ExecutorService envios = Executors.newVirtualThreadPerTaskExecutor();
    private static final Logger LOG = LoggerFactory.getLogger(AvisosEnVivo.class);
    private final SecureRandom azar = new SecureRandom();

    public String emitirTicket(Sesion sesion) {
        Instant ahora = Instant.now();
        tickets.values().removeIf(t -> t.vence().isBefore(ahora));
        byte[] bytes = new byte[24];
        azar.nextBytes(bytes);
        String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tickets.put(ticket, new Suscriptor(sesion.usuarioId(), sesion.rol(), sesion.sesionId(),
                sesion.estacionId(), ahora.plus(VIGENCIA_TICKET)));
        return ticket;
    }

    /** Un ticket sirve una sola vez; null si no existe o venció. */
    public Suscriptor canjear(String ticket) {
        Suscriptor s = ticket == null ? null : tickets.remove(ticket);
        return s != null && s.vence().isAfter(Instant.now()) ? s : null;
    }

    public SseEmitter suscribirAdministrador() {
        return registrar(administradores, null);
    }

    /** Para pruebas: suscribe una conexión ya armada como administrador. */
    void suscribirAdministrador(SseEmitter conexion) {
        administradores.add(conexion);
    }

    /** Para pruebas: quita una conexión armada con suscribirAdministrador. */
    void quitarAdministrador(SseEmitter conexion) {
        administradores.remove(conexion);
    }

    /** La terminal del operador: además de su respuesta, recibe precios, bloqueos de su estación y su caja. */
    public SseEmitter suscribirOperador(Long sesionId, Short estacionId, Integer usuarioId) {
        SseEmitter conexion = registrar(operadores.computeIfAbsent(sesionId, id -> ConcurrentHashMap.newKeySet()),
                terminales);
        terminales.put(conexion, new Terminal(estacionId, usuarioId));
        return conexion;
    }

    /** Envía un evento; si la conexión se cortó, la descarta. */
    public void enviar(SseEmitter conexion, String evento, Object datos) {
        try {
            conexion.send(SseEmitter.event().name(evento).data(datos));
        } catch (IOException | IllegalStateException e) {
            conexion.complete();
        } catch (RuntimeException e) {
            // Una conexión rota (error al escribir, del contenedor...) nunca debe afectar a la operación
            // ni a las demás conexiones: se descarta y se sigue.
            LOG.warn("Se descarta una conexión de avisos: {}", e.toString());
            descartar(conexion);
        }
    }

    /** Quita la conexión de todos los grupos y la cierra, sin dejar escapar ningún error. */
    private void descartar(SseEmitter conexion) {
        administradores.remove(conexion);
        operadores.values().forEach(grupo -> grupo.remove(conexion));
        terminales.remove(conexion);
        try {
            conexion.complete();
        } catch (RuntimeException e) {
            LOG.debug("La conexión ya estaba cerrada: {}", e.toString());
        }
    }

    /**
     * Envía a cada conexión en su propio hilo virtual: un cliente lento no demora la venta (que dispara
     * el aviso al confirmarse) ni a los demás suscriptores.
     */
    private void enviarATodos(Collection<SseEmitter> conexiones, String evento, Object datos) {
        for (SseEmitter conexion : List.copyOf(conexiones)) {
            envios.execute(() -> enviar(conexion, evento, datos));
        }
    }

    @PreDestroy
    void cerrar() {
        envios.shutdown();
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

    // ---------- operación en vivo (después del commit: nunca un aviso de algo que se deshizo) ----------

    @TransactionalEventListener(fallbackExecution = true)
    public void alRegistrarVenta(EventosDeOperacion.VentaRegistrada evento) {
        enviarATodos(administradores, "venta", evento);
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alActualizarComprobante(EventosDeOperacion.ComprobanteActualizado evento) {
        enviarATodos(administradores, "comprobante", evento);
    }

    /** El administrador ve toda caja; el operador, solo la suya. */
    @TransactionalEventListener(fallbackExecution = true)
    public void alCambiarCaja(EventosDeOperacion.CajaCambiada evento) {
        enviarATodos(administradores, "caja", evento);
        enviarATodos(terminales.entrySet().stream().filter(t -> evento.operadorId().equals(t.getValue().usuarioId()))
                .map(Map.Entry::getKey).toList(), "caja", evento);
    }

    /**
     * El administrador ve todo precio. Sin estación, el precio vale para todas y llega a todas las terminales; con
     * estación, solo a las terminales de esa estación.
     */
    @TransactionalEventListener(fallbackExecution = true)
    public void alCambiarPrecio(EventosDeOperacion.PrecioCambiado evento) {
        enviarATodos(administradores, "precio", evento);
        if (evento.estacionId() == null) {
            enviarATodos(terminales.keySet(), "precio", evento);
        } else {
            enviarATodos(terminales.entrySet().stream()
                    .filter(t -> evento.estacionId().equals(t.getValue().estacionId()))
                    .map(Map.Entry::getKey).toList(), "precio", evento);
        }
    }

    /** El administrador ve toda estación; la terminal, solo la suya. */
    @TransactionalEventListener(fallbackExecution = true)
    public void alBloquearEstacion(EventosDeOperacion.EstacionBloqueada evento) {
        enviarATodos(administradores, "bloqueo", evento);
        enviarATodos(terminales.entrySet().stream().filter(t -> evento.estacionId().equals(t.getValue().estacionId()))
                .map(Map.Entry::getKey).toList(), "bloqueo", evento);
    }

    /**
     * Nació una novedad (docs/v2/backend.md 4.29): solo la señal, para que el panel pida GET /novedades en ese
     * momento. Lo llama Novedades después de confirmarla.
     */
    public void avisarNovedad(long numero) {
        enviarATodos(administradores, "novedad", Map.of("numero", numero));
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

    /** Si el grupo es de terminales, el registro de su estación y caja también se limpia al cerrarse. */
    private SseEmitter registrar(Set<SseEmitter> grupo, Map<SseEmitter, Terminal> destinos) {
        SseEmitter conexion = new SseEmitter(DURACION_CONEXION.toMillis());
        grupo.add(conexion);
        Runnable quitar = () -> {
            grupo.remove(conexion);
            if (destinos != null) {
                destinos.remove(conexion);
            }
        };
        conexion.onCompletion(quitar);
        conexion.onTimeout(quitar);
        conexion.onError(e -> quitar.run());
        return conexion;
    }
}
