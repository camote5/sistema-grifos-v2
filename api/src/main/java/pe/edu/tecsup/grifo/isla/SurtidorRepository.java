package pe.edu.tecsup.grifo.isla;

import org.springframework.data.jpa.repository.JpaRepository;

public interface SurtidorRepository extends JpaRepository<Surtidor, Integer> {

    boolean existsByCodigo(String codigo);
}
