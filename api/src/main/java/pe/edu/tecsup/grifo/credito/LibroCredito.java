package pe.edu.tecsup.grifo.credito;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.PeriodoCredito;
import pe.edu.tecsup.grifo.venta.Venta;

/**
 * El libro de crédito de cada empresa: un movimiento por consumo, pago o anulación en su período (el
 * mes calendario en hora de Lima, representado por su día 1). De él salen la deuda y el estado de cada mes.
 */
@Service
public class LibroCredito {

    private final MovimientoCreditoRepository movimientos;
    private final JdbcTemplate jdbc;
    private final DevolucionCreditoRepository devoluciones;

    public LibroCredito(MovimientoCreditoRepository movimientos, JdbcTemplate jdbc,
            DevolucionCreditoRepository devoluciones) {
        this.movimientos = movimientos;
        this.jdbc = jdbc;
        this.devoluciones = devoluciones;
    }

    /**
     * Anula la parte a crédito de una venta (nota de crédito). Sin saldo a favor: baja lo pendiente de su
     * mes y lo que ya estaba pagado queda como devolución que el administrador registra.
     */
    public void anularConsumo(Cliente cliente, Venta venta, BigDecimal monto, OffsetDateTime ahora) {
        LocalDate periodo = periodoDeLaVenta(cliente, venta);
        BigDecimal pendiente = periodos(cliente.getId()).stream().filter(p -> p.mes().equals(periodo))
                .map(PeriodoCredito::pendiente).findFirst().orElse(BigDecimal.ZERO).max(BigDecimal.ZERO);
        BigDecimal baja = monto.min(pendiente);
        if (baja.signum() > 0) {
            movimientos.save(new MovimientoCredito(cliente, periodo, MovimientoCredito.ANULACION, baja, venta, null,
                    ahora, null));
            cliente.ajustarSaldo(baja.negate());
        }
        BigDecimal aDevolver = monto.subtract(baja);
        if (aDevolver.signum() > 0) {
            devoluciones.save(new DevolucionCredito(cliente, venta, aDevolver, ahora));
        }
    }

    /**
     * El período en el libro de una venta a crédito: el de su consumo. Una venta de antes de V19 no tiene
     * consumo propio: su deuda quedó en el saldo inicial del mes del despliegue, y ahí van su anulación y su
     * devolución. Sin saldo inicial (la empresa no debía nada), el mes de la venta.
     */
    public LocalDate periodoDeLaVenta(Cliente cliente, Venta venta) {
        movimientos.flush(); // la consulta va por JDBC: que vea los movimientos de esta transacción
        LocalDate periodo = jdbc.query("SELECT coalesce((SELECT min(periodo) FROM movimiento_credito "
                + "WHERE venta_id = ? AND tipo = 'CONSUMO'), (SELECT min(periodo) FROM movimiento_credito "
                + "WHERE cliente_id = ? AND tipo = 'SALDO_INICIAL'))",
                fila -> fila.next() ? fila.getObject(1, LocalDate.class) : null, venta.getId(), cliente.getId());
        return periodo != null ? periodo : periodoDe(venta.getFechaHora());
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

    /**
     * Los meses de la línea, del más antiguo al más nuevo, con lo cargado, lo pagado y lo pendiente. La base
     * suma los movimientos por mes y tipo: con años de historial no se cargan todos en memoria.
     */
    public List<PeriodoCredito> periodos(Integer clienteId) {
        movimientos.flush(); // la consulta va por JDBC: que vea los movimientos de esta transacción
        Map<LocalDate, BigDecimal[]> porMes = new TreeMap<>();
        jdbc.query("SELECT periodo, tipo, sum(monto) AS total FROM movimiento_credito WHERE cliente_id = ? "
                + "GROUP BY periodo, tipo", fila -> {
                    BigDecimal[] sumas = porMes.computeIfAbsent(fila.getObject("periodo", LocalDate.class),
                            mes -> new BigDecimal[] {BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2)});
                    BigDecimal monto = fila.getBigDecimal("total");
                    String tipo = fila.getString("tipo");
                    switch (tipo) {
                        case MovimientoCredito.SALDO_INICIAL, MovimientoCredito.CONSUMO -> sumas[0] = sumas[0].add(monto);
                        case MovimientoCredito.ANULACION -> sumas[0] = sumas[0].subtract(monto);
                        case MovimientoCredito.PAGO -> sumas[1] = sumas[1].add(monto);
                        case MovimientoCredito.ANULACION_PAGO -> sumas[1] = sumas[1].subtract(monto);
                        default -> throw new IllegalStateException("Movimiento desconocido " + tipo);
                    }
                }, clienteId);
        return porMes.entrySet().stream().map(e -> {
            BigDecimal cargado = e.getValue()[0];
            BigDecimal pagado = e.getValue()[1];
            BigDecimal pendiente = cargado.subtract(pagado);
            String estado = pendiente.signum() == 0 && cargado.signum() > 0 ? "PAGADO"
                    : pagado.signum() > 0 && pendiente.signum() > 0 ? "PARCIAL" : "PENDIENTE";
            return new PeriodoCredito(e.getKey(), cargado, pagado, pendiente, estado);
        }).toList();
    }

    /** Lo que se debe de los meses anteriores a {@code mes}: si es más que cero, la línea está en falta. */
    public BigDecimal pendienteAntesDe(Integer clienteId, LocalDate mes) {
        return periodos(clienteId).stream().filter(p -> p.mes().isBefore(mes)).map(PeriodoCredito::pendiente)
                .filter(p -> p.signum() > 0).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** El mes más antiguo con deuda antes de {@code mes}, o null. */
    public LocalDate primerMesEnFaltaAntesDe(Integer clienteId, LocalDate mes) {
        return periodos(clienteId).stream().filter(p -> p.mes().isBefore(mes) && p.pendiente().signum() > 0)
                .map(PeriodoCredito::mes).findFirst().orElse(null);
    }

    public void registrar(MovimientoCredito movimiento) {
        movimientos.save(movimiento);
    }
}
