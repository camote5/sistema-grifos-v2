package pe.edu.tecsup.grifo.credito;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface DevolucionCreditoRepository extends JpaRepository<DevolucionCredito, Integer> {

    @Query("SELECT d FROM DevolucionCredito d WHERE d.cliente.id = :clienteId ORDER BY d.creadaEn, d.id")
    List<DevolucionCredito> deCliente(Integer clienteId);

    @Query("SELECT d FROM DevolucionCredito d WHERE d.cliente.id = :clienteId AND d.estado = 'PENDIENTE' "
            + "ORDER BY d.creadaEn, d.id")
    List<DevolucionCredito> pendientesDe(Integer clienteId);

    /** La devolución con su fila bloqueada: dos registros a la vez no se pisan el medio ni la referencia. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM DevolucionCredito d WHERE d.id = :id")
    Optional<DevolucionCredito> paraActualizar(Integer id);
}
