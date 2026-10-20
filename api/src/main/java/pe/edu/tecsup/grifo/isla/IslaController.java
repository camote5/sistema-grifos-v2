package pe.edu.tecsup.grifo.isla;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.isla.dto.IslaResponse;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.ActivoRequest;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.IslaActualizacion;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.IslaRequest;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.MangueraActualizacion;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.MangueraRequest;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.SurtidorRequest;

/**
 * Islas, surtidores y mangueras (GRIFO-31). Consultar: cualquier rol, porque el playero elige
 * dónde trabaja (GRIFO-36). Crear y modificar: solo ADMIN. Permisos en SeguridadConfig.
 */
@RestController
@RequestMapping("/api/v1/islas")
public class IslaController {

    private final IslaService servicio;

    public IslaController(IslaService servicio) {
        this.servicio = servicio;
    }

    /** Estructura completa de las estaciones; ?estacionId= para una sola. */
    @GetMapping
    public List<IslaResponse> listar(@RequestParam(defaultValue = "false") boolean soloActivas,
            @RequestParam(required = false) Short estacionId) {
        return servicio.listar(soloActivas, estacionId);
    }

    @GetMapping("/{id}")
    public IslaResponse buscar(@PathVariable Short id) {
        return servicio.buscar(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public IslaResponse crear(@Valid @RequestBody IslaRequest solicitud) {
        return servicio.crearIsla(solicitud);
    }

    @PutMapping("/{id}")
    public IslaResponse actualizar(@PathVariable Short id, @Valid @RequestBody IslaActualizacion cambios) {
        return servicio.actualizarIsla(id, cambios);
    }

    @PostMapping("/{id}/surtidores")
    @ResponseStatus(HttpStatus.CREATED)
    public IslaResponse crearSurtidor(@PathVariable Short id, @Valid @RequestBody SurtidorRequest solicitud) {
        return servicio.crearSurtidor(id, solicitud);
    }

    @PutMapping("/{id}/surtidores/{surtidorId}")
    public IslaResponse cambiarActivoSurtidor(@PathVariable Short id, @PathVariable Integer surtidorId,
            @Valid @RequestBody ActivoRequest cambios) {
        return servicio.cambiarActivoSurtidor(id, surtidorId, cambios.activo());
    }

    @PostMapping("/{id}/surtidores/{surtidorId}/mangueras")
    @ResponseStatus(HttpStatus.CREATED)
    public IslaResponse crearManguera(@PathVariable Short id, @PathVariable Integer surtidorId,
            @Valid @RequestBody MangueraRequest solicitud) {
        return servicio.crearManguera(id, surtidorId, solicitud);
    }

    @PutMapping("/{id}/surtidores/{surtidorId}/mangueras/{mangueraId}")
    public IslaResponse actualizarManguera(@PathVariable Short id, @PathVariable Integer surtidorId,
            @PathVariable Integer mangueraId, @Valid @RequestBody MangueraActualizacion cambios) {
        return servicio.actualizarManguera(id, surtidorId, mangueraId, cambios);
    }
}
