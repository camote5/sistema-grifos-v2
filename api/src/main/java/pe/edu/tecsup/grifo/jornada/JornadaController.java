package pe.edu.tecsup.grifo.jornada;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.jornada.dto.JornadaDtos.CorreccionRequest;
import pe.edu.tecsup.grifo.jornada.dto.JornadaDtos.JornadaResponse;

/**
 * Jornadas (docs/v2/backend.md 4.14). La jornada actual y «Cerrar turno»: el OPERADOR, la suya.
 * Corregir entrada y salida con motivo: ADMIN.
 */
@RestController
@RequestMapping("/api/v1/jornadas")
public class JornadaController {

    private final JornadaService servicio;

    public JornadaController(JornadaService servicio) {
        this.servicio = servicio;
    }

    @GetMapping("/actual")
    public JornadaResponse actual(@AuthenticationPrincipal Jwt token) {
        return servicio.actual(Sesion.de(token));
    }

    @PostMapping("/actual/cierre")
    public JornadaResponse cerrar(@AuthenticationPrincipal Jwt token) {
        return servicio.cerrarActual(Sesion.de(token));
    }

    @PutMapping("/{id}")
    public JornadaResponse corregir(@PathVariable Integer id, @Valid @RequestBody CorreccionRequest cambios,
            @AuthenticationPrincipal Jwt token) {
        return servicio.corregir(id, cambios, Sesion.de(token));
    }
}
