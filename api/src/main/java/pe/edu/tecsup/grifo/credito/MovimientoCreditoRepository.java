package pe.edu.tecsup.grifo.credito;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import pe.edu.tecsup.grifo.venta.Venta;

public interface MovimientoCreditoRepository extends JpaRepository<MovimientoCredito, Long> {

    @Query("SELECT m FROM MovimientoCredito m WHERE m.cliente.id = :clienteId ORDER BY m.periodo, m.id")
    List<MovimientoCredito> porCliente(Integer clienteId);

    /** Las ventas a crédito de una empresa en un rango [desde, hasta), por la fecha de la venta. */
    @Query("""
            SELECT m.venta FROM MovimientoCredito m
            WHERE m.cliente.id = :clienteId AND m.tipo = 'CONSUMO'
              AND m.venta.fechaHora >= :desde AND m.venta.fechaHora < :hasta
            ORDER BY m.venta.fechaHora, m.venta.id""")
    List<Venta> ventasACredito(Integer clienteId, OffsetDateTime desde,
            OffsetDateTime hasta);

    @Query("SELECT m FROM MovimientoCredito m WHERE m.pago.id = :pagoId AND m.tipo = 'PAGO' ORDER BY m.periodo")
    List<MovimientoCredito> aplicacionesDe(Integer pagoId);
}
