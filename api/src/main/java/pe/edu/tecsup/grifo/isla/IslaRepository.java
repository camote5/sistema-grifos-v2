package pe.edu.tecsup.grifo.isla;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface IslaRepository extends JpaRepository<Isla, Short> {

    boolean existsByEstacionIdAndCodigo(Short estacionId, String codigo);

    Optional<Isla> findByEstacionIdAndNumero(Short estacionId, Short numero);
}
