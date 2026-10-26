package pe.edu.tecsup.grifo.terminal;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.ActivacionResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.ActivarRequest;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.CredencialResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.RechazoRequest;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.SesionResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.SolicitudResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalActualizacion;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalRequest;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalResponse;

/**
 * Terminales y sesiones. Consultar: ADMIN y DUENO. Registrar, activar, cerrar sesiones y aprobar o
 * rechazar ingresos: ADMIN.
 */
@RestController
@RequestMapping("/api/v1/terminales")
public class TerminalController {

    private final TerminalService servicio;

    public TerminalController(TerminalService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<TerminalResponse> listar(@RequestParam(required = false) Short estacionId) {
        return servicio.listar(estacionId);
    }

    @GetMapping("/{id}")
    public TerminalResponse buscar(@PathVariable Integer id) {
        return servicio.buscar(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TerminalResponse crear(@Valid @RequestBody TerminalRequest solicitud) {
        return servicio.crear(solicitud);
    }

    @PutMapping("/{id}")
    public TerminalResponse actualizar(@PathVariable Integer id, @Valid @RequestBody TerminalActualizacion cambios) {
        return servicio.actualizar(id, cambios);
    }

    /** Genera el código de activación del equipo (vence en 15 minutos). */
    @PostMapping("/{id}/activacion")
    @ResponseStatus(HttpStatus.CREATED)
    public ActivacionResponse generarActivacion(@PathVariable Integer id) {
        return servicio.generarActivacion(id);
    }

    /** Lo llama el panel desde el navegador del equipo: entrega la credencial una sola vez. */
    @PostMapping("/activar")
    public CredencialResponse activar(@Valid @RequestBody ActivarRequest solicitud) {
        return servicio.activar(solicitud.codigo());
    }

    /** En qué terminal trabajó cada usuario un día dado (hoy si no se indica). */
    @GetMapping("/sesiones")
    public List<SesionResponse> sesiones(@RequestParam(required = false) LocalDate fecha,
            @RequestParam(required = false) Integer usuarioId, @RequestParam(required = false) Integer terminalId,
            @RequestParam(required = false) Short estacionId) {
        return servicio.historial(fecha, usuarioId, terminalId, estacionId);
    }

    /** Ingresos de operadores que esperan aprobación (4.2). */
    @GetMapping("/solicitudes")
    public List<SolicitudResponse> solicitudes(@RequestParam(required = false) Short estacionId) {
        return servicio.pendientes(estacionId);
    }

    @PostMapping("/sesiones/{id}/aprobar")
    public SesionResponse aprobar(@PathVariable Long id, @AuthenticationPrincipal Jwt token) {
        return servicio.aprobar(id, Sesion.de(token));
    }

    @PostMapping("/sesiones/{id}/rechazar")
    public SesionResponse rechazar(@PathVariable Long id, @Valid @RequestBody RechazoRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        return servicio.rechazar(id, solicitud.motivo(), Sesion.de(token));
    }

    @PostMapping("/sesiones/{id}/cerrar")
    public SesionResponse cerrarSesion(@PathVariable Long id) {
        return servicio.cerrarPorAdministrador(id);
    }
}
