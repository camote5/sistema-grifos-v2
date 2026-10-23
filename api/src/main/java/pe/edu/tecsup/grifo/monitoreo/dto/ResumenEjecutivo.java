package pe.edu.tecsup.grifo.monitoreo.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import pe.edu.tecsup.grifo.comun.Volumen;

/**
 * Resumen ejecutivo de todas las estaciones (prototipo "Resumen ejecutivo" de la app del dueño):
 * el consolidado del día y el detalle de cada estación.
 */
public record ResumenEjecutivo(LocalDate fecha, long estaciones, long estacionesBloqueadas, long islasActivas,
        long islas, long ventas, BigDecimal total, BigDecimal galones, Map<String, BigDecimal> porMedioDePago,
        BigDecimal ayerMismaHora, BigDecimal variacion, long alertas, List<EstacionEnVivo> detalle,
        OffsetDateTime actualizadoEn, List<Volumen> volumenes) {
}
