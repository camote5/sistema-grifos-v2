package pe.edu.tecsup.grifo.central.sede;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SedeRepository extends JpaRepository<Sede, Short> {

    Optional<Sede> findByCodigo(String codigo);

    Optional<Sede> findByNumeroSerie(short numeroSerie);

    List<Sede> findAllByOrderByCodigo();
}
