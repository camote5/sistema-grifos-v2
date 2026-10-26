package pe.edu.tecsup.grifo.usuario;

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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.ClaveRequest;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.PinRequest;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.UsuarioActualizacion;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.UsuarioDetalle;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.UsuarioRequest;

/** Cuentas de acceso. Solo ADMIN. */
@RestController
@RequestMapping("/api/v1/usuarios")
public class UsuarioController {

    private final UsuarioService servicio;

    public UsuarioController(UsuarioService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<UsuarioDetalle> listar(@RequestParam(required = false) String rol,
            @RequestParam(required = false) String q) {
        return servicio.listar(rol, q);
    }

    @GetMapping("/{id}")
    public UsuarioDetalle buscar(@PathVariable Integer id) {
        return servicio.buscar(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UsuarioDetalle crear(@Valid @RequestBody UsuarioRequest datos) {
        return servicio.crear(datos);
    }

    @PutMapping("/{id}")
    public UsuarioDetalle actualizar(@PathVariable Integer id, @Valid @RequestBody UsuarioActualizacion cambios,
            @AuthenticationPrincipal Jwt token) {
        return servicio.actualizar(id, cambios, Sesion.de(token));
    }

    @PostMapping("/{id}/clave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void restablecerClave(@PathVariable Integer id, @Valid @RequestBody ClaveRequest solicitud) {
        servicio.restablecerClave(id, solicitud.password());
    }

    @PostMapping("/{id}/pin")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void asignarPin(@PathVariable Integer id, @Valid @RequestBody PinRequest solicitud) {
        servicio.asignarPin(id, solicitud.pin());
    }
}
