package pe.edu.tecsup.grifo.estacion;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.BloqueoRequest;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EmpresaRequest;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EmpresaResponse;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EstacionActualizacion;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EstacionRequest;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EstacionResponse;

/** Estaciones y datos de la empresa. Consultar: cualquier persona con sesión. Cambiar: ADMIN. */
@RestController
public class EstacionController {

    private final EstacionService servicio;

    public EstacionController(EstacionService servicio) {
        this.servicio = servicio;
    }

    @GetMapping("/api/v1/estaciones")
    public List<EstacionResponse> listar(@RequestParam(defaultValue = "false") boolean soloActivas) {
        return servicio.listar(soloActivas);
    }

    @GetMapping("/api/v1/estaciones/{id}")
    public EstacionResponse buscar(@PathVariable Short id) {
        return servicio.buscar(id);
    }

    @PostMapping("/api/v1/estaciones")
    @ResponseStatus(HttpStatus.CREATED)
    public EstacionResponse crear(@Valid @RequestBody EstacionRequest solicitud) {
        return servicio.crear(solicitud);
    }

    @PutMapping("/api/v1/estaciones/{id}")
    public EstacionResponse actualizar(@PathVariable Short id, @Valid @RequestBody EstacionActualizacion cambios) {
        return servicio.actualizar(id, cambios);
    }

    /** Bloqueo remoto de emergencia: ADMIN y DUENO. */
    @PostMapping("/api/v1/estaciones/{id}/bloqueo")
    public EstacionResponse cambiarBloqueo(@PathVariable Short id, @Valid @RequestBody BloqueoRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        return servicio.cambiarBloqueo(id, solicitud.bloquear(), solicitud.motivo(), Sesion.de(token).usuarioId());
    }

    @GetMapping("/api/v1/empresa")
    public EmpresaResponse empresa() {
        return servicio.empresa();
    }

    @PutMapping("/api/v1/empresa")
    public EmpresaResponse guardarEmpresa(@Valid @RequestBody EmpresaRequest datos) {
        return servicio.guardarEmpresa(datos);
    }
}
