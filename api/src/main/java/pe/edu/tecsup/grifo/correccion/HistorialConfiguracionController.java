package pe.edu.tecsup.grifo.correccion;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.correccion.HistorialConfiguracion.Cambio;

/** Historial de cambios de la configuración (4.11). Lo consultan el administrador y el dueño. */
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
            @Pattern(regexp = "ISLA|SURTIDOR|MANGUERA|TANQUE|PRODUCTO",
                    message = "La entidad debe ser ISLA, SURTIDOR, MANGUERA, TANQUE o PRODUCTO") String entidad,
            @RequestParam(required = false) Integer entidadId,
            @RequestParam(defaultValue = "100") @Min(1) @Max(500) int limite) {
        return historial.listar(entidad, entidadId, limite);
    }
}
