package pe.edu.tecsup.grifo.reporte;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.reporte.dto.Reporte;
import pe.edu.tecsup.grifo.reporte.dto.SerieDeVentas;

/**
 * Reportes agregados. ADMIN, DUENO y la cuenta de servicio REPORTES (la IA). estacionId opcional:
 * sin él, el reporte es de toda la empresa.
 */
@RestController
@RequestMapping("/api/v1/reportes")
public class ReporteController {

    private static final int DIAS_MAXIMOS_DE_SERIE = 92;
    private static final int ANIO_MINIMO = 2000;
    private static final int ANIO_MAXIMO = 2100;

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

    /**
     * Ventas por día y estación de un rango (hasta 92 días), para los gráficos de la app del dueño. Las
     * fechas se leen aquí, no en Spring, para que un valor mal escrito o ausente responda 422 con mensaje.
     */
    @GetMapping("/serie")
    public List<SerieDeVentas.PuntoDeSerie> serie(@RequestParam(required = false) String desde,
            @RequestParam(required = false) String hasta, @RequestParam(required = false) Short estacionId) {
        LocalDate[] rango = rango(desde, hasta);
        return servicio.serie(rango[0], rango[1], estacionId);
    }

    /** Lo vendido por día entre todas las estaciones (o la elegida), con el mismo rango y validación que /serie. */
    @GetMapping("/serie/dias")
    public List<SerieDeVentas.TotalDeDia> serieDeDias(@RequestParam(required = false) String desde,
            @RequestParam(required = false) String hasta, @RequestParam(required = false) Short estacionId) {
        LocalDate[] rango = rango(desde, hasta);
        return servicio.totalesPorDia(rango[0], rango[1], estacionId);
    }

    private static LocalDate[] rango(String desde, String hasta) {
        LocalDate primero = fecha("desde", desde);
        LocalDate ultimo = fecha("hasta", hasta);
        if (primero.isAfter(ultimo)) {
            throw new ReglaDeNegocioException("«desde» no puede ser posterior a «hasta»");
        }
        if (ChronoUnit.DAYS.between(primero, ultimo) + 1 > DIAS_MAXIMOS_DE_SERIE) {
            throw new ReglaDeNegocioException("El rango no puede pasar de " + DIAS_MAXIMOS_DE_SERIE + " días");
        }
        return new LocalDate[] {primero, ultimo};
    }

    private static LocalDate fecha(String nombre, String valor) {
        if (valor == null || valor.isBlank()) {
            throw new ReglaDeNegocioException("«" + nombre + "» es obligatorio");
        }
        LocalDate fecha;
        try {
            fecha = LocalDate.parse(valor.trim());
        } catch (DateTimeParseException e) {
            throw new ReglaDeNegocioException("«" + nombre + "» debe tener el formato 2026-10-20");
        }
        if (fecha.getYear() < ANIO_MINIMO || fecha.getYear() > ANIO_MAXIMO) {
            throw new ReglaDeNegocioException("«" + nombre + "» debe estar entre los años " + ANIO_MINIMO + " y " + ANIO_MAXIMO);
        }
        return fecha;
    }
}
