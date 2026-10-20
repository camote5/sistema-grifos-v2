package pe.edu.tecsup.grifo.inventario;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.inventario.dto.MedicionDtos.MedicionRequest;
import pe.edu.tecsup.grifo.inventario.dto.MedicionDtos.MedicionResponse;

/**
 * Mediciones físicas de los tanques (GRIFO-27). Registrar: solo ADMIN. Consultar: cualquier rol.
 * Permisos en SeguridadConfig, bajo /api/v1/mediciones.
 */
@RestController
@RequestMapping("/api/v1/mediciones")
public class MedicionController {

    private final MedicionService servicio;

    public MedicionController(MedicionService servicio) {
        this.servicio = servicio;
    }

    /** Mediciones de un rango de días (sin fechas, las de hoy). Filtro opcional: tanqueId. */
    @GetMapping
    public List<MedicionResponse> listar(@RequestParam(required = false) LocalDate desde,
            @RequestParam(required = false) LocalDate hasta, @RequestParam(required = false) Integer tanqueId) {
        return servicio.listar(desde, hasta, tanqueId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MedicionResponse registrar(@Valid @RequestBody MedicionRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        return servicio.registrar(solicitud, ((Number) token.getClaim("uid")).intValue());
    }
}
