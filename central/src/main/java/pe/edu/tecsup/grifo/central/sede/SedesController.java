package pe.edu.tecsup.grifo.central.sede;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.central.consolidado.Consolidado;
import pe.edu.tecsup.grifo.central.consolidado.Lote;
import pe.edu.tecsup.grifo.central.sede.Dtos.Bloqueo;
import pe.edu.tecsup.grifo.central.sede.Dtos.OrdenDto;
import pe.edu.tecsup.grifo.central.sede.Dtos.SedeCambio;
import pe.edu.tecsup.grifo.central.sede.Dtos.SedeConClave;
import pe.edu.tecsup.grifo.central.sede.Dtos.SedeDto;
import pe.edu.tecsup.grifo.central.sede.Dtos.SedeNueva;

/** Las sedes de la empresa, para el dueño. */
@RestController
public class SedesController {

    private final ServicioDeSedes servicio;

    private final Consolidado consolidado;

    public SedesController(ServicioDeSedes servicio, Consolidado consolidado) {
        this.servicio = servicio;
        this.consolidado = consolidado;
    }

    /** Hasta dónde sincronizó la sede y cuántas filas suyas tiene el centro. */
    @GetMapping("/api/v1/sedes/{codigo}/sincronizacion")
    public Lote.Sincronizacion sincronizacion(@PathVariable String codigo) {
        return consolidado.estado(codigo);
    }

    @GetMapping("/api/v1/sedes")
    public List<SedeDto> listar() {
        return servicio.listar();
    }

    @GetMapping("/api/v1/sedes/{codigo}")
    public SedeDto ver(@PathVariable String codigo) {
        return servicio.ver(codigo);
    }

    @PostMapping("/api/v1/sedes")
    @ResponseStatus(HttpStatus.CREATED)
    public SedeConClave registrar(@Valid @RequestBody SedeNueva nueva) {
        return servicio.registrar(nueva);
    }

    @PutMapping("/api/v1/sedes/{codigo}")
    public SedeDto corregir(@PathVariable String codigo, @Valid @RequestBody SedeCambio cambio) {
        return servicio.corregir(codigo, cambio);
    }

    @PostMapping("/api/v1/sedes/{codigo}/clave")
    public SedeConClave renovarClave(@PathVariable String codigo) {
        return servicio.renovarClave(codigo);
    }

    /** Bloqueo de emergencia: la sede lo aplica en su siguiente latido (hasta 30 s). */
    @PostMapping("/api/v1/sedes/{codigo}/bloqueo")
    public SedeDto bloquear(@PathVariable String codigo, @Valid @RequestBody Bloqueo bloqueo,
            @AuthenticationPrincipal Jwt token) {
        return servicio.cambiarBloqueo(codigo, bloqueo.bloquear(), bloqueo.motivo(), token.getSubject());
    }

    @GetMapping("/api/v1/sedes/{codigo}/ordenes")
    public List<OrdenDto> ordenes(@PathVariable String codigo) {
        return servicio.ordenesDe(codigo);
    }
}
