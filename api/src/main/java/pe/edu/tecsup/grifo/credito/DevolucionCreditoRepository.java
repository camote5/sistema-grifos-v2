package pe.edu.tecsup.grifo.credito;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DevolucionCreditoRepository extends JpaRepository<DevolucionCredito, Integer> {

    @Query("SELECT d FROM DevolucionCredito d WHERE d.cliente.id = :clienteId ORDER BY d.creadaEn, d.id")
    List<DevolucionCredito> deCliente(Integer clienteId);

    @Query("SELECT d FROM DevolucionCredito d WHERE d.cliente.id = :clienteId AND d.estado = 'PENDIENTE' "
            + "ORDER BY d.creadaEn, d.id")
    List<DevolucionCredito> pendientesDe(Integer clienteId);
}
