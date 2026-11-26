package pe.edu.tecsup.grifo.central.dueno;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DuenoRepository extends JpaRepository<Dueno, Integer> {

    Optional<Dueno> findByUsername(String username);

    /** Con candado: dos ingresos a la vez de la misma cuenta se atienden uno tras otro y los fallos se cuentan todos. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT d FROM Dueno d WHERE d.username = :username")
    Optional<Dueno> bloquear(String username);
}
