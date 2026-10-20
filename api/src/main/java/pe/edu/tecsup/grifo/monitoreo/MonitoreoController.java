package pe.edu.tecsup.grifo.monitoreo;

import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo;
import pe.edu.tecsup.grifo.monitoreo.dto.ResumenEjecutivo;

/** Monitoreo en vivo para la app del dueño. ADMIN y DUENO. */
@RestController
@RequestMapping("/api/v1/monitoreo")
public class MonitoreoController {

    private final MonitoreoService servicio;

    public MonitoreoController(MonitoreoService servicio) {
        this.servicio = servicio;
    }

    /** Consolidado de todas las estaciones con su detalle: la pantalla "Resumen ejecutivo". */
    @GetMapping("/resumen")
    public ResumenEjecutivo resumen(@AuthenticationPrincipal Jwt token) {
        return servicio.resumen(Sesion.de(token));
    }

    /** Todas las estaciones activas. */
    @GetMapping("/estaciones")
    public List<EstacionEnVivo> todas(@AuthenticationPrincipal Jwt token) {
        return servicio.todas(Sesion.de(token));
    }

    @GetMapping("/estaciones/{id}")
    public EstacionEnVivo una(@PathVariable Short id, @AuthenticationPrincipal Jwt token) {
        return servicio.una(id, Sesion.de(token));
    }
}
