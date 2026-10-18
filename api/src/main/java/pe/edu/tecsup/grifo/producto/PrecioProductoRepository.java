package pe.edu.tecsup.grifo.producto;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface PrecioProductoRepository extends JpaRepository<PrecioProducto, Integer> {

    Optional<PrecioProducto> findByProductoIdAndVigenteHastaIsNull(Integer productoId);

    /** Precios vigentes de varios productos a la vez, para armar un listado sin N+1 consultas. */
    List<PrecioProducto> findByProductoIdInAndVigenteHastaIsNull(Collection<Integer> productoIds);

    List<PrecioProducto> findByProductoIdOrderByVigenteDesdeDesc(Integer productoId);

    long countByProductoIdAndVigenteHastaIsNull(Integer productoId);

    /** El precio que regía en un instante: desde incluido, hasta excluido (GRIFO-38). */
    @Query("""
            SELECT p FROM PrecioProducto p
            WHERE p.producto.id = :productoId AND p.vigenteDesde <= :instante
              AND (p.vigenteHasta IS NULL OR p.vigenteHasta > :instante)""")
    Optional<PrecioProducto> buscarVigenteEn(Integer productoId, OffsetDateTime instante);
}
