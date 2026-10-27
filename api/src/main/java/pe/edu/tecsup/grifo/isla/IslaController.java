package pe.edu.tecsup.grifo.isla;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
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
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.IslaActualizacion;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.IslaRequest;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.MangueraActualizacion;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.MangueraRequest;
import pe.edu.tecsup.grifo.isla.dto.Solicitudes.SurtidorActualizacion;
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
    public IslaResponse crear(@Valid @RequestBody IslaRequest solicitud, @AuthenticationPrincipal Jwt token) {
        return servicio.agregarSiguiente(solicitud, usuarioId(token));
    }

    @PutMapping("/{id}")
    public IslaResponse actualizar(@PathVariable Short id, @Valid @RequestBody IslaActualizacion cambios,
            @AuthenticationPrincipal Jwt token) {
        return servicio.actualizarIsla(id, cambios, usuarioId(token));
    }

    /** Corregir un error de registro: plazo de 1 hora y sin movimientos (docs/v2/backend.md, 4.11). */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void eliminar(@PathVariable Short id, @AuthenticationPrincipal Jwt token) {
        servicio.eliminarIsla(id, usuarioId(token));
    }

    @PostMapping("/{id}/surtidores")
    @ResponseStatus(HttpStatus.CREATED)
    public IslaResponse crearSurtidor(@PathVariable Short id, @Valid @RequestBody SurtidorRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        return servicio.crearSurtidor(id, solicitud, usuarioId(token));
    }

    @PutMapping("/{id}/surtidores/{surtidorId}")
    public IslaResponse actualizarSurtidor(@PathVariable Short id, @PathVariable Integer surtidorId,
            @Valid @RequestBody SurtidorActualizacion cambios, @AuthenticationPrincipal Jwt token) {
        return servicio.actualizarSurtidor(id, surtidorId, cambios, usuarioId(token));
    }

    @DeleteMapping("/{id}/surtidores/{surtidorId}")
    public IslaResponse eliminarSurtidor(@PathVariable Short id, @PathVariable Integer surtidorId,
            @AuthenticationPrincipal Jwt token) {
        return servicio.eliminarSurtidor(id, surtidorId, usuarioId(token));
    }

    @PostMapping("/{id}/surtidores/{surtidorId}/mangueras")
    @ResponseStatus(HttpStatus.CREATED)
    public IslaResponse crearManguera(@PathVariable Short id, @PathVariable Integer surtidorId,
            @Valid @RequestBody MangueraRequest solicitud, @AuthenticationPrincipal Jwt token) {
        return servicio.crearManguera(id, surtidorId, solicitud, usuarioId(token));
    }

    @PutMapping("/{id}/surtidores/{surtidorId}/mangueras/{mangueraId}")
    public IslaResponse actualizarManguera(@PathVariable Short id, @PathVariable Integer surtidorId,
            @PathVariable Integer mangueraId, @Valid @RequestBody MangueraActualizacion cambios,
            @AuthenticationPrincipal Jwt token) {
        return servicio.actualizarManguera(id, surtidorId, mangueraId, cambios, usuarioId(token));
    }

    @DeleteMapping("/{id}/surtidores/{surtidorId}/mangueras/{mangueraId}")
    public IslaResponse eliminarManguera(@PathVariable Short id, @PathVariable Integer surtidorId,
            @PathVariable Integer mangueraId, @AuthenticationPrincipal Jwt token) {
        return servicio.eliminarManguera(id, surtidorId, mangueraId, usuarioId(token));
    }

    /** Id del usuario que hace la petición, tomado del claim "uid" del token. */
    private static Integer usuarioId(Jwt token) {
        return ((Number) token.getClaim("uid")).intValue();
    }
}
