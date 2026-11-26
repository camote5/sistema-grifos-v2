package pe.edu.tecsup.grifo.reporte.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import pe.edu.tecsup.grifo.comun.Volumen;

/**
 * Serie de ventas por día y estación (docs/v2/backend.md 4.7). Una fila por día de Lima y estación
 * con ventas vigentes; los días sin ventas no vienen.
 */
public final class SerieDeVentas {

    private SerieDeVentas() {
    }

    /** volumenes: lo vendido ese día en esa estación, por unidad (gal y m³ no se suman). */
    public record PuntoDeSerie(LocalDate fecha, Short estacionId, String estacionCodigo, long ventas,
            BigDecimal total, List<Volumen> volumenes) {
    }

    /** Lo vendido un día entre todas las estaciones del alcance (o la elegida): una fila por día con ventas. */
    public record TotalDeDia(LocalDate fecha, long ventas, BigDecimal total, List<Volumen> volumenes) {
    }
}
