package pe.edu.tecsup.grifo.jornada;

import java.time.LocalDate;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.jornada.dto.JornadaDtos.JornadaResponse;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.Anomalia;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ResumenDeTrabajador;

/**
 * Horas del personal (docs/v2/backend.md 4.14): resumen por período (por defecto la quincena actual),
 * jornadas de un trabajador y anomalías. Solo ADMIN.
 */
@RestController
@RequestMapping("/api/v1/personal")
public class PersonalController {

    private final ResumenDePersonal servicio;
    private final HistorialLaboral historial;

    public PersonalController(ResumenDePersonal servicio, HistorialLaboral historial) {
        this.servicio = servicio;
        this.historial = historial;
    }

    /** Desde su ingreso hasta el fin de su contrato vigente (4.24). */
    @GetMapping("/{trabajadorId}/historial-laboral")
    public pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.HistorialLaboralResponse historialLaboral(
            @PathVariable Integer trabajadorId) {
        return historial.de(trabajadorId);
    }

    @GetMapping("/resumen")
    public List<ResumenDeTrabajador> resumen(@RequestParam(required = false) LocalDate desde,
            @RequestParam(required = false) LocalDate hasta) {
        return servicio.resumen(desde, hasta);
    }

    @GetMapping("/{trabajadorId}/jornadas")
    public List<JornadaResponse> jornadas(@PathVariable Integer trabajadorId,
            @RequestParam(required = false) LocalDate desde, @RequestParam(required = false) LocalDate hasta) {
        return servicio.jornadasDe(trabajadorId, desde, hasta);
    }

    @GetMapping("/anomalias")
    public List<Anomalia> anomalias(@RequestParam(required = false) LocalDate desde,
            @RequestParam(required = false) LocalDate hasta) {
        return servicio.anomalias(desde, hasta);
    }
}
