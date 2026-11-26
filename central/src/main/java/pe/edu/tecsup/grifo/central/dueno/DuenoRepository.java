package pe.edu.tecsup.grifo.central.dueno;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DuenoRepository extends JpaRepository<Dueno, Integer> {

    Optional<Dueno> findByUsername(String username);
}
