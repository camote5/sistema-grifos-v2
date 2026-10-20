package pe.edu.tecsup.grifo.cliente;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ClienteRepository extends JpaRepository<Cliente, Integer> {

    boolean existsByRuc(String ruc);

    Optional<Cliente> findByRuc(String ruc);

    /** Bloquea la fila: dos ventas a crédito simultáneas no pueden pasar juntas el límite. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Cliente c WHERE c.id = :id")
    Optional<Cliente> paraActualizar(Integer id);
}
