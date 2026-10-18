package pe.edu.tecsup.grifo.recepcion;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.recepcion.dto.RecepcionDtos.RecepcionRequest;
import pe.edu.tecsup.grifo.recepcion.dto.RecepcionDtos.RecepcionResponse;

/**
 * Recepción de cisternas (GRIFO-25). Registrar: solo ADMIN. Consultar: cualquier rol.
 * Permisos en SeguridadConfig, bajo /api/v1/recepciones.
 */
@RestController
@RequestMapping("/api/v1/recepciones")
public class RecepcionController {

    private final RecepcionService servicio;

    public RecepcionController(RecepcionService servicio) {
        this.servicio = servicio;
    }

    /** Recepciones de un rango de días (sin fechas, las de hoy). Filtro opcional: tanqueId. */
    @GetMapping
    public List<RecepcionResponse> listar(@RequestParam(required = false) LocalDate desde,
            @RequestParam(required = false) LocalDate hasta, @RequestParam(required = false) Integer tanqueId) {
        return servicio.listar(desde, hasta, tanqueId);
    }

    @GetMapping("/{id}")
    public RecepcionResponse buscar(@PathVariable Integer id) {
        return servicio.buscar(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RecepcionResponse registrar(@Valid @RequestBody RecepcionRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        return servicio.registrar(solicitud, ((Number) token.getClaim("uid")).intValue());
    }
}
