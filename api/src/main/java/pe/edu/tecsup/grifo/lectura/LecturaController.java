package pe.edu.tecsup.grifo.lectura;

import jakarta.validation.Valid;
import java.time.LocalDate;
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
import pe.edu.tecsup.grifo.lectura.dto.LecturaDtos.AperturaRequest;
import pe.edu.tecsup.grifo.lectura.dto.LecturaDtos.CierreRequest;
import pe.edu.tecsup.grifo.lectura.dto.LecturaDtos.LecturaResponse;

/**
 * Lecturas de contómetro (GRIFO-32). Registrar: PLAYERO y ADMIN. Consultar: cualquier rol,
 * porque el cajero las usa para cuadrar la caja. Permisos en SeguridadConfig, bajo /api/v1/lecturas.
 */
@RestController
@RequestMapping("/api/v1/lecturas")
public class LecturaController {

    private final LecturaService servicio;

    public LecturaController(LecturaService servicio) {
        this.servicio = servicio;
    }

    /** Lecturas de un día. Sin fecha, las de hoy. Filtros opcionales: turnoId y mangueraId. */
    @GetMapping
    public List<LecturaResponse> listar(@RequestParam(required = false) LocalDate fecha,
            @RequestParam(required = false) Short turnoId, @RequestParam(required = false) Integer mangueraId) {
        return servicio.listar(fecha, turnoId, mangueraId);
    }

    /** Abre el turno de una manguera con la lectura inicial del contómetro. */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public LecturaResponse abrir(@Valid @RequestBody AperturaRequest solicitud, @AuthenticationPrincipal Jwt token) {
        return servicio.abrir(solicitud, ((Number) token.getClaim("uid")).intValue());
    }

    /** Cierra el turno con la lectura final; la respuesta trae los galones despachados. */
    @PutMapping("/{id}/final")
    public LecturaResponse cerrar(@PathVariable Integer id, @Valid @RequestBody CierreRequest solicitud) {
        return servicio.cerrar(id, solicitud.lecturaFinal());
    }
}
