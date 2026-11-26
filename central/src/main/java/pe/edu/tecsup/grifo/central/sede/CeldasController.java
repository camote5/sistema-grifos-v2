package pe.edu.tecsup.grifo.central.sede;

import jakarta.validation.Valid;
import java.security.Principal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.central.sede.Dtos.Latido;
import pe.edu.tecsup.grifo.central.sede.Dtos.RespuestaAlLatido;

/** Lo que las celdas le dicen al centro. Siempre empieza la celda: el centro nunca la llama. */
@RestController
public class CeldasController {

    private final ServicioDeSedes servicio;

    public CeldasController(ServicioDeSedes servicio) {
        this.servicio = servicio;
    }

    /** La celda informa cómo está y recibe las órdenes que tiene pendientes. La sede es la de su clave. */
    @PostMapping("/api/v1/celdas/latido")
    public RespuestaAlLatido latido(Principal celda, @Valid @RequestBody Latido latido) {
        return servicio.latido(celda.getName(), latido);
    }
}
