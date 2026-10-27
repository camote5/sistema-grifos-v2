package pe.edu.tecsup.grifo.tanque;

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
import pe.edu.tecsup.grifo.tanque.dto.TanqueDtos.TanqueActualizacion;
import pe.edu.tecsup.grifo.tanque.dto.TanqueDtos.TanqueRequest;
import pe.edu.tecsup.grifo.tanque.dto.TanqueDtos.TanqueResponse;

/**
 * Tanques (GRIFO-23). Consultar: cualquier rol. Crear y editar: solo ADMIN. Permisos en
 * SeguridadConfig, bajo /api/v1/tanques. El stock de cada tanque es GRIFO-26.
 */
@RestController
@RequestMapping("/api/v1/tanques")
public class TanqueController {

    private final TanqueService servicio;

    public TanqueController(TanqueService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<TanqueResponse> listar(@RequestParam(defaultValue = "false") boolean soloActivos,
            @RequestParam(required = false) Short estacionId) {
        return servicio.listar(soloActivos, estacionId);
    }

    @GetMapping("/{id}")
    public TanqueResponse buscar(@PathVariable Integer id) {
        return servicio.buscar(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TanqueResponse crear(@Valid @RequestBody TanqueRequest solicitud, @AuthenticationPrincipal Jwt token) {
        return servicio.crear(solicitud, usuarioId(token));
    }

    /**
     * Edita los niveles de alerta y el estado. Código, producto y capacidad solo se corrigen en la
     * primera hora y sin movimientos (docs/v2/backend.md, 4.11).
     */
    @PutMapping("/{id}")
    public TanqueResponse actualizar(@PathVariable Integer id, @Valid @RequestBody TanqueActualizacion cambios,
            @AuthenticationPrincipal Jwt token) {
        return servicio.actualizar(id, cambios, usuarioId(token));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void eliminar(@PathVariable Integer id, @AuthenticationPrincipal Jwt token) {
        servicio.eliminar(id, usuarioId(token));
    }

    /** Retira un ramal libre del tanque (docs/v2/backend.md 4.13). */
    @DeleteMapping("/{id}/ramales/{ramalId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void retirarRamal(@PathVariable Integer id, @PathVariable Integer ramalId, @AuthenticationPrincipal Jwt token) {
        servicio.retirarRamal(id, ramalId, usuarioId(token));
    }

    /** Id del usuario que hace la petición, tomado del claim "uid" del token. */
    private static Integer usuarioId(Jwt token) {
        return ((Number) token.getClaim("uid")).intValue();
    }
}
