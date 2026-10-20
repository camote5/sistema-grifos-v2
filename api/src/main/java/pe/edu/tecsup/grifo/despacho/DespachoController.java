package pe.edu.tecsup.grifo.despacho;

import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.despacho.dto.DespachoDtos.DespachoResponse;

/**
 * Despachos (GRIFO-38). En la v2 solo se consultan: cada despacho nace con su venta en la terminal
 * (POST /api/v1/ventas). Permisos en SeguridadConfig, bajo /api/v1/despachos.
 */
@RestController
@RequestMapping("/api/v1/despachos")
public class DespachoController {

    private final DespachoService servicio;

    public DespachoController(DespachoService servicio) {
        this.servicio = servicio;
    }

    /** Despachos de un día. Sin fecha, los de hoy. Filtros opcionales: mangueraId y trabajadorId. */
    @GetMapping
    public List<DespachoResponse> listar(@RequestParam(required = false) LocalDate fecha,
            @RequestParam(required = false) Integer mangueraId, @RequestParam(required = false) Integer trabajadorId) {
        return servicio.listar(fecha, mangueraId, trabajadorId);
    }

    @GetMapping("/{id}")
    public DespachoResponse buscar(@PathVariable Long id) {
        return servicio.buscar(id);
    }
}
