package pe.edu.tecsup.grifo.inventario;

import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.inventario.dto.StockResponse;

/**
 * Stock por tanque (GRIFO-26). Solo consulta, para cualquier rol: el playero ve cuánto queda
 * antes de despachar. Permisos en SeguridadConfig, bajo /api/v1/tanques.
 */
@RestController
@RequestMapping("/api/v1/tanques")
public class StockController {

    private final StockService servicio;

    public StockController(StockService servicio) {
        this.servicio = servicio;
    }

    @GetMapping("/stock")
    public List<StockResponse> listar(@RequestParam(defaultValue = "false") boolean soloActivos,
            @RequestParam(required = false) Short estacionId) {
        return servicio.listar(soloActivos, estacionId);
    }

    @GetMapping("/{id}/stock")
    public StockResponse calcularStock(@PathVariable Integer id) {
        return servicio.calcularStock(id);
    }
}
