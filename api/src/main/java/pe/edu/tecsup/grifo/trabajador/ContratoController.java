package pe.edu.tecsup.grifo.trabajador;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.AnulacionRequest;
import pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.ContratoRequest;
import pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.ContratoResponse;
import pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.TerminoRequest;

/** Contratos de un trabajador (4.24). Consultan el administrador y el dueño; registra y termina el administrador. */
@RestController
@RequestMapping("/api/v1/trabajadores/{trabajadorId}/contratos")
public class ContratoController {

    private final ContratoService servicio;

    public ContratoController(ContratoService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<ContratoResponse> listar(@PathVariable Integer trabajadorId) {
        return servicio.listar(trabajadorId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ContratoResponse registrar(@PathVariable Integer trabajadorId, @Valid @RequestBody ContratoRequest datos,
            @AuthenticationPrincipal Jwt token) {
        return servicio.registrar(trabajadorId, datos, Sesion.de(token).usuarioId());
    }

    /** Un contrato mal registrado (4.24): deja de contar, pero queda en la lista y en el historial. */
    @PostMapping("/{contratoId}/anulacion")
    public ContratoResponse anular(@PathVariable Integer trabajadorId, @PathVariable Integer contratoId,
            @Valid @RequestBody AnulacionRequest datos, @AuthenticationPrincipal Jwt token) {
        return servicio.anular(trabajadorId, contratoId, datos, Sesion.de(token).usuarioId());
    }

    @PostMapping("/{contratoId}/termino")
    public ContratoResponse terminar(@PathVariable Integer trabajadorId, @PathVariable Integer contratoId,
            @Valid @RequestBody TerminoRequest datos, @AuthenticationPrincipal Jwt token) {
        return servicio.terminar(trabajadorId, contratoId, datos, Sesion.de(token).usuarioId());
    }
}
