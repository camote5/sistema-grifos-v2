package pe.edu.tecsup.grifo.credito;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface MovimientoCreditoRepository extends JpaRepository<MovimientoCredito, Long> {

    @Query("SELECT m FROM MovimientoCredito m WHERE m.cliente.id = :clienteId ORDER BY m.periodo, m.id")
    List<MovimientoCredito> porCliente(Integer clienteId);

    @Query("SELECT m FROM MovimientoCredito m WHERE m.pago.id = :pagoId AND m.tipo = 'PAGO' ORDER BY m.periodo")
    List<MovimientoCredito> aplicacionesDe(Integer pagoId);
}
