package pe.edu.tecsup.grifo.tanque;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.tanque.dto.RamalResponse;

/** Ramales de los tanques: para elegir uno libre al conectar o reasignar una manguera (4.13). */
@RestController
@RequestMapping("/api/v1/ramales")
public class RamalController {

    private final TanqueService servicio;

    public RamalController(TanqueService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<RamalResponse> listar(@RequestParam(required = false) Short estacionId,
            @RequestParam(defaultValue = "false") boolean soloLibres) {
        return servicio.listarRamales(estacionId, soloLibres);
    }
}
