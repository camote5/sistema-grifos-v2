package pe.edu.tecsup.grifo.reporte;

import java.time.LocalDate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.reporte.dto.Reporte;

/**
 * Reportes agregados. ADMIN, DUENO y la cuenta de servicio REPORTES (la IA). estacionId opcional:
 * sin él, el reporte es de toda la empresa.
 */
@RestController
@RequestMapping("/api/v1/reportes")
public class ReporteController {

    private final ReporteService servicio;

    public ReporteController(ReporteService servicio) {
        this.servicio = servicio;
    }

    /** ?fecha=2026-10-20; sin fecha, hoy. */
    @GetMapping("/diario")
    public Reporte diario(@RequestParam(required = false) LocalDate fecha,
            @RequestParam(required = false) Short estacionId) {
        return servicio.generar(Periodo.diario(fecha), estacionId);
    }

    /** ?semana=2026-W43 (lunes a domingo); sin semana, la actual. */
    @GetMapping("/semanal")
    public Reporte semanal(@RequestParam(required = false) String semana,
            @RequestParam(required = false) Short estacionId) {
        return servicio.generar(Periodo.semanal(semana), estacionId);
    }

    /** ?mes=2026-10; sin mes, el actual. */
    @GetMapping("/mensual")
    public Reporte mensual(@RequestParam(required = false) String mes,
            @RequestParam(required = false) Short estacionId) {
        return servicio.generar(Periodo.mensual(mes), estacionId);
    }
}
