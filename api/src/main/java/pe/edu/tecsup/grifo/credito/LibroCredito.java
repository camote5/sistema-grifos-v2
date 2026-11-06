package pe.edu.tecsup.grifo.credito;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.venta.Venta;

/**
 * El libro de crédito de cada empresa: un movimiento por consumo, pago o anulación en su período (el
 * mes calendario en hora de Lima, representado por su día 1). De él salen la deuda y el estado de cada mes.
 */
@Service
public class LibroCredito {

    private final MovimientoCreditoRepository movimientos;
    private final JdbcTemplate jdbc;

    public LibroCredito(MovimientoCreditoRepository movimientos, JdbcTemplate jdbc) {
        this.movimientos = movimientos;
        this.jdbc = jdbc;
    }

    /** El período de una fecha: el día 1 de su mes en hora de Lima (23:59 del día 30 es de ese mes). */
    public static LocalDate periodoDe(OffsetDateTime fecha) {
        return fecha.atZoneSameInstant(Fechas.ZONA).toLocalDate().withDayOfMonth(1);
    }

    public void consumo(Cliente cliente, Venta venta, BigDecimal monto, OffsetDateTime ahora) {
        movimientos.save(new MovimientoCredito(cliente, periodoDe(venta.getFechaHora()), MovimientoCredito.CONSUMO,
                monto, venta, null, ahora, null));
    }

    /** Lo cargado a crédito por una unidad en un día (hora de Lima), sin las ventas anuladas. */
    public BigDecimal consumoDelDia(Integer unidadId, LocalDate dia) {
        OffsetDateTime desde = dia.atStartOfDay(Fechas.ZONA).toOffsetDateTime();
        return jdbc.queryForObject("""
                SELECT coalesce(sum(p.monto), 0) FROM pago_venta p JOIN venta v ON v.id = p.venta_id
                WHERE v.unidad_id = ? AND p.medio_pago = 'CREDITO' AND v.estado <> 'ANULADA'
                  AND v.fecha_hora >= ? AND v.fecha_hora < ?""", BigDecimal.class, unidadId, desde, desde.plusDays(1));
    }
}
