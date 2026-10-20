package pe.edu.tecsup.grifo.terminal;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TerminalRepository extends JpaRepository<Terminal, Integer> {

    boolean existsByEstacionIdAndCodigo(Short estacionId, String codigo);

    Optional<Terminal> findByCredencialHash(String credencialHash);

    Optional<Terminal> findByActivacionHash(String activacionHash);
}
