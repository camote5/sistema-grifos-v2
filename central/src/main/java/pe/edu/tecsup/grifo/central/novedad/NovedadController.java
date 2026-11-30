package pe.edu.tecsup.grifo.central.novedad;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.central.comun.DatoInvalidoException;

/** Las novedades de todas las sedes para el dueño, con la misma ruta y forma que en una sede (docs/v2/backend.md 4.29). */
@RestController
public class NovedadController {

    private final NovedadesDelCentro novedades;

    public NovedadController(NovedadesDelCentro novedades) {
        this.novedades = novedades;
    }

    @GetMapping("/api/v1/novedades")
    public NovedadesDelCentro.Pagina listar(@RequestParam(required = false) Long despuesDe,
            @RequestParam(defaultValue = "50") int limite, @RequestParam(required = false) String sede) {
        if (limite < 1 || limite > 100) {
            throw new DatoInvalidoException("limite va de 1 a 100");
        }
        return novedades.despuesDe(despuesDe, limite, sede);
    }
}
