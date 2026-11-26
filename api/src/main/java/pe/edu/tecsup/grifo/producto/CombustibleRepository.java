package pe.edu.tecsup.grifo.producto;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CombustibleRepository extends JpaRepository<Combustible, String> {

    List<Combustible> findAllByOrderByOrden();
}
