package pe.edu.tecsup.grifo.isla;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SurtidorRepository extends JpaRepository<Surtidor, Integer> {

    /** El código del surtidor es único dentro de la estación de su isla (v2). */
    boolean existsByIslaEstacionIdAndCodigo(Short estacionId, String codigo);
}
