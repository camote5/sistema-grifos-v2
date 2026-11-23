package pe.edu.tecsup.grifo.aviso;

import jakarta.servlet.http.HttpServletResponse;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.terminal.ActivacionDeEquipos;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.terminal.TerminalService;

/**
 * Avisos en vivo (docs/v2/backend.md, 4.2). El panel pide un ticket con su token y el navegador
 * abre GET /api/v1/eventos?ticket=... El administrador recibe "pendientes", "solicitud",
 * "resuelta", "activacion" y "activacion-resuelta"; el operador que espera, "aprobada" o "rechazada".
 */
@RestController
public class AvisoController {

    private final AvisosEnVivo avisos;
    private final TerminalService terminales;
    private final ActivacionDeEquipos activaciones;
    private final List<String> origenes;

    public AvisoController(AvisosEnVivo avisos, TerminalService terminales, ActivacionDeEquipos activaciones,
            @Value("${grifo.avisos.origenes:}") String origenes) {
        this.avisos = avisos;
        this.terminales = terminales;
        this.activaciones = activaciones;
        this.origenes = Arrays.stream(origenes.split(",")).map(String::trim).filter(o -> !o.isEmpty()).toList();
    }

    /** Cualquiera con token, también el operador que espera la aprobación. */
    @PostMapping("/api/v1/auth/eventos/ticket")
    public Map<String, String> ticket(@AuthenticationPrincipal Jwt token) {
        return Map.of("ticket", avisos.emitirTicket(Sesion.de(token)));
    }

    /** Público, pero exige un ticket vigente. */
    @GetMapping(path = "/api/v1/eventos", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public ResponseEntity<SseEmitter> conectar(@RequestParam(required = false) String ticket,
            @RequestHeader(name = "Origin", required = false) String origen, HttpServletResponse respuesta) {
        AvisosEnVivo.Suscriptor suscriptor = avisos.canjear(ticket);
        if (suscriptor == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        // Sin búfer en nginx: cada evento llega apenas se envía.
        respuesta.setHeader("X-Accel-Buffering", "no");
        respuesta.setHeader("Cache-Control", "no-cache");
        if (origen != null && origenes.contains(origen)) {
            respuesta.setHeader("Access-Control-Allow-Origin", origen);  // desarrollo: panel y API en puertos distintos
        }
        if ("ADMIN".equals(suscriptor.rol()) || "DUENO".equals(suscriptor.rol())) {
            SseEmitter conexion = avisos.suscribirAdministrador();
            avisos.enviar(conexion, "pendientes", Map.of("total", terminales.pendientes(null).size(),
                    "equipos", activaciones.pendientes().size()));
            return ResponseEntity.ok(conexion);
        }
        if (suscriptor.sesionId() == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        SseEmitter conexion = avisos.suscribirOperador(suscriptor.sesionId(), suscriptor.estacionId(), suscriptor.usuarioId());
        // Un primer evento abre la conexión en el navegador (sin datos, EventSource sigue "conectando").
        avisos.enviar(conexion, "conectado", Map.of("sesionId", suscriptor.sesionId()));
        // Si el administrador respondió antes de que la pantalla se conectara, se avisa ya.
        SesionTerminal sesion = terminales.sesionDe(new Sesion(suscriptor.usuarioId(), null, suscriptor.rol(), null,
                suscriptor.sesionId(), null));
        if (!sesion.estaPendiente()) {
            avisos.enviar(conexion, sesion.estaAprobada() ? "aprobada" : "rechazada",
                    new AvisosEnVivo.Resolucion(sesion.getId(), sesion.getEstado(), sesion.getMotivoRechazo()));
        }
        return ResponseEntity.ok(conexion);
    }
}
