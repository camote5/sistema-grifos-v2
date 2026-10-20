package pe.edu.tecsup.grifo.isla;

import org.springframework.data.jpa.repository.JpaRepository;

public interface IslaRepository extends JpaRepository<Isla, Short> {

    boolean existsByEstacionIdAndCodigo(Short estacionId, String codigo);
}
