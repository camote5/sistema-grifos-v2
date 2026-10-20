package pe.edu.tecsup.grifo.tanque;

import org.springframework.data.jpa.repository.JpaRepository;

public interface TanqueRepository extends JpaRepository<Tanque, Integer> {

    boolean existsByEstacionIdAndCodigo(Short estacionId, String codigo);
}
