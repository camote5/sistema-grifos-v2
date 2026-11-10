package pe.edu.tecsup.grifo.terminal;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.ActivacionPendiente;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.AprobacionRequest;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.CanjeRequest;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.CodigoDeActivacion;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.EquipoResponse;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.SolicitudCreada;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.SolicitudRequest;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.CredencialResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.RechazoRequest;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalResponse;

/**
 * Activación de equipos como terminales (docs/v2/backend.md, 4.1). Lo que hace el equipo es
 * público (/api/v1/activacion/**); lo que hace el administrador, con su token (las reglas de
 * /api/v1/terminales/**: ADMIN y DUENO consultan, solo ADMIN aprueba o rechaza).
 */
@RestController
public class ActivacionController {

    private final ActivacionDeEquipos servicio;

    public ActivacionController(ActivacionDeEquipos servicio) {
        this.servicio = servicio;
    }

    @PostMapping("/api/v1/activacion/solicitudes")
    @ResponseStatus(HttpStatus.CREATED)
    public SolicitudCreada solicitar(@Valid @RequestBody SolicitudRequest solicitud) {
        return servicio.solicitar(solicitud.referencia());
    }

    @PostMapping("/api/v1/activacion/canje")
    public CredencialResponse canjear(@Valid @RequestBody CanjeRequest canje) {
        return servicio.canjear(canje.solicitudId(), canje.secreto(), canje.codigo());
    }

    @GetMapping("/api/v1/terminales/activaciones")
    public List<ActivacionPendiente> pendientes() {
        return servicio.pendientes();
    }

    @PostMapping("/api/v1/terminales/activaciones/{id}/aprobar")
    public CodigoDeActivacion aprobar(@PathVariable Long id, @Valid @RequestBody AprobacionRequest aprobacion,
            @AuthenticationPrincipal Jwt token) {
        return servicio.aprobar(id, aprobacion.terminalId(), Sesion.de(token));
    }

    @PostMapping("/api/v1/terminales/activaciones/{id}/rechazar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void rechazar(@PathVariable Long id, @Valid @RequestBody RechazoRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        servicio.rechazar(id, solicitud.motivo(), Sesion.de(token));
    }

    /** Los equipos que tuvo la terminal: el vinculado, los reemplazados y los desvinculados (V22). */
    @GetMapping("/api/v1/terminales/{id}/equipos")
    public List<EquipoResponse> equipos(@PathVariable Integer id) {
        return servicio.equipos(id);
    }

    /** Quita la terminal al equipo vinculado: su navegador ya no entra (V22). */
    @PostMapping("/api/v1/terminales/{id}/desvincular")
    public TerminalResponse desvincular(@PathVariable Integer id, @AuthenticationPrincipal Jwt token) {
        return servicio.desvincular(id, Sesion.de(token));
    }
}
