package pe.edu.tecsup.grifo.inventario;

import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.inventario.dto.MermaResponse;

/**
 * Merma por tanque (GRIFO-27). Solo consulta, para cualquier rol. Permisos en SeguridadConfig,
 * bajo /api/v1/tanques.
 */
@RestController
@RequestMapping("/api/v1/tanques")
public class MermaController {

    private final MermaService servicio;

    public MermaController(MermaService servicio) {
        this.servicio = servicio;
    }

    /** Merma de los tanques activos con su última medición hasta el día indicado (hoy si no se indica). */
    @GetMapping("/merma")
    public List<MermaResponse> listar(@RequestParam(required = false) LocalDate fecha,
            @RequestParam(required = false) Short estacionId) {
        return servicio.listar(fecha, estacionId);
    }

    @GetMapping("/{id}/merma")
    public MermaResponse calcularMerma(@PathVariable Integer id, @RequestParam(required = false) LocalDate fecha) {
        return servicio.calcularMerma(id, fecha);
    }
}
