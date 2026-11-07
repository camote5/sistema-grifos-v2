package pe.edu.tecsup.grifo.credito;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PagoClienteRepository extends JpaRepository<PagoCliente, Integer> {

    @Query("SELECT p FROM PagoCliente p WHERE p.cliente.id = :clienteId ORDER BY p.fechaHora, p.id")
    List<PagoCliente> deCliente(Integer clienteId);

    Optional<PagoCliente> findByUuid(UUID uuid);
}
