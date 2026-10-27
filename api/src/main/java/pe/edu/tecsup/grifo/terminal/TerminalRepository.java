package pe.edu.tecsup.grifo.terminal;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface TerminalRepository extends JpaRepository<Terminal, Integer> {

    boolean existsByEstacionIdAndCodigo(Short estacionId, String codigo);

    Optional<Terminal> findByCredencialHash(String credencialHash);

    /** Bloqueada al asignarla a un equipo: dos aprobaciones a la vez no dejan dos códigos vigentes. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM Terminal t WHERE t.id = :id")
    Optional<Terminal> paraActualizar(Integer id);

}
