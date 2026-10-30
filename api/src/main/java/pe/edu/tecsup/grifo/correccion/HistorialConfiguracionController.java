package pe.edu.tecsup.grifo.correccion;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.correccion.HistorialConfiguracion.Cambio;

/**
 * Historial de cambios de la configuración (4.11). Lo consultan el administrador y el dueño. Los
 * cambios de la programación del personal (PROGRAMA, 4.14) son solo del administrador y solo
 * aparecen si se piden con entidad=PROGRAMA.
 */
@RestController
@Validated
@RequestMapping("/api/v1/historial-configuracion")
public class HistorialConfiguracionController {

    private final HistorialConfiguracion historial;

    public HistorialConfiguracionController(HistorialConfiguracion historial) {
        this.historial = historial;
    }

    @GetMapping
    public List<Cambio> listar(
            @RequestParam(required = false)
            @Pattern(regexp = "ISLA|SURTIDOR|MANGUERA|TANQUE|PRODUCTO|PROGRAMA",
                    message = "La entidad debe ser ISLA, SURTIDOR, MANGUERA, TANQUE, PRODUCTO o PROGRAMA") String entidad,
            @RequestParam(required = false) Integer entidadId,
            @RequestParam(defaultValue = "100") @Min(1) @Max(500) int limite, @AuthenticationPrincipal Jwt token) {
        if (HistorialConfiguracion.PROGRAMA.equals(entidad) && !Sesion.de(token).esAdmin()) {
            throw new AccesoDenegadoException("La programación del personal es solo del administrador");
        }
        return historial.listar(entidad, entidadId, limite);
    }
}
