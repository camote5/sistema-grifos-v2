package pe.edu.tecsup.grifo.precios.precio;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ParametroPrecioRepository extends JpaRepository<ParametroPrecio, Long> {

    Optional<ParametroPrecio> findBySedeIdAndProductoId(Long sedeId, Long productoId);
}
