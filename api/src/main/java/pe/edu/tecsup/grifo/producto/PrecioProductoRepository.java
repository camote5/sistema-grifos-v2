package pe.edu.tecsup.grifo.producto;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PrecioProductoRepository extends JpaRepository<PrecioProducto, Integer> {

    Optional<PrecioProducto> findByProductoIdAndVigenteHastaIsNull(Integer productoId);

    /** Precios vigentes de varios productos a la vez, para armar un listado sin N+1 consultas. */
    List<PrecioProducto> findByProductoIdInAndVigenteHastaIsNull(Collection<Integer> productoIds);

    List<PrecioProducto> findByProductoIdOrderByVigenteDesdeDesc(Integer productoId);

    long countByProductoIdAndVigenteHastaIsNull(Integer productoId);
}
