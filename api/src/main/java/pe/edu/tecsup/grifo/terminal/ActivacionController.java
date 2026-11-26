package pe.edu.tecsup.grifo.terminal;

import jakarta.validation.Valid;
import java.time.Duration;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.auth.AuthController;
import pe.edu.tecsup.grifo.auth.CookiesDeSesion;
import pe.edu.tecsup.grifo.comun.CampoObligatorioException;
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
    private final CookiesDeSesion cookies;

    public ActivacionController(ActivacionDeEquipos servicio, CookiesDeSesion cookies) {
        this.servicio = servicio;
        this.cookies = cookies;
    }

    /**
     * Con la cabecera del navegador el secreto viaja en la cookie grifo_activacion (HttpOnly) y no en el
     * cuerpo, que lo trae en null.
     */
    @PostMapping("/api/v1/activacion/solicitudes")
    public ResponseEntity<SolicitudCreada> solicitar(@Valid @RequestBody SolicitudRequest solicitud,
            @RequestHeader(name = AuthController.CLIENTE, required = false) String cliente) {
        SolicitudCreada creada = servicio.solicitar(solicitud.referencia());
        if (!"navegador".equals(cliente)) {
            return ResponseEntity.status(HttpStatus.CREATED).body(creada);
        }
        // Aprobar reinicia el plazo a 15 minutos: aprobada al final, la solicitud sirve 30 + 15 minutos.
        Duration vida = ActivacionDeEquipos.VIGENCIA_SOLICITUD.plus(ActivacionDeEquipos.VIGENCIA_CODIGO);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(HttpHeaders.SET_COOKIE, cookies.activacion(creada.secreto(), vida).toString())
                .body(new SolicitudCreada(creada.solicitudId(), null, creada.venceEn()));
    }

    /**
     * Con la cabecera del navegador el secreto se toma de la cookie si el cuerpo no lo trae; la credencial
     * queda en la cookie grifo_terminal y no en el cuerpo, que la trae en null.
     */
    @PostMapping("/api/v1/activacion/canje")
    public ResponseEntity<CredencialResponse> canjear(@Valid @RequestBody CanjeRequest canje,
            @RequestHeader(name = AuthController.CLIENTE, required = false) String cliente,
            @CookieValue(name = CookiesDeSesion.ACTIVACION_EN_PETICION, required = false) String cookie) {
        boolean navegador = "navegador".equals(cliente);
        String secreto = canje.secreto();
        if (navegador && (secreto == null || secreto.isBlank())) {
            secreto = cookie;
        }
        CampoObligatorioException.exigir(secreto, "secreto", "Falta el secreto del equipo");
        CredencialResponse respuesta = servicio.canjear(canje.solicitudId(), secreto, canje.codigo());
        if (!navegador) {
            return ResponseEntity.ok(respuesta);
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.terminal(respuesta.credencial()).toString())
                .header(HttpHeaders.SET_COOKIE, cookies.borrarActivacion().toString())
                .body(new CredencialResponse(respuesta.terminal(), null));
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
