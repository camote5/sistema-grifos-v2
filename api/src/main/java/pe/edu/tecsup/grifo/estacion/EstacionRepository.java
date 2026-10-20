package pe.edu.tecsup.grifo.estacion;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EstacionRepository extends JpaRepository<Estacion, Short> {

    boolean existsByCodigo(String codigo);

    boolean existsByCodigoSunat(String codigoSunat);

    Optional<Estacion> findByCodigo(String codigo);
}
