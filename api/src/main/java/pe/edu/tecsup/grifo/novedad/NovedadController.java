package pe.edu.tecsup.grifo.novedad;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Las novedades de la sede (docs/v2/backend.md 4.29): el administrador y el dueño. */
@RestController
@RequestMapping("/api/v1/novedades")
public class NovedadController {

    private final Novedades novedades;

    public NovedadController(Novedades novedades) {
        this.novedades = novedades;
    }

    @GetMapping
    public Novedades.Pagina listar(@RequestParam(required = false) Long despuesDe,
            @RequestParam(defaultValue = "50") @Min(1) @Max(100) int limite) {
        return novedades.despuesDe(despuesDe, limite);
    }
}
