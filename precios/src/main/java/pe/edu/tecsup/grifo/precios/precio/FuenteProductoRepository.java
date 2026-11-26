package pe.edu.tecsup.grifo.precios.precio;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FuenteProductoRepository extends JpaRepository<FuenteProducto, Long> {

    Optional<FuenteProducto> findByProductoId(Long productoId);
}
