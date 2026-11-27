package pe.edu.tecsup.grifo.producto;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface PrecioProductoRepository extends JpaRepository<PrecioProducto, Integer> {

    /** El precio vigente de toda la empresa (sin estación). El panel de productos muestra este. */
    Optional<PrecioProducto> findByProductoIdAndEstacionIdIsNullAndVigenteHastaIsNull(Integer productoId);

    /** El vigente de una estación concreta, para que el sincronizador lo cierre al llegar uno nuevo. */
    Optional<PrecioProducto> findByProductoIdAndEstacionIdAndVigenteHastaIsNull(Integer productoId, Short estacionId);

    /** Precios de toda la empresa de varios productos a la vez, para armar un listado sin N+1 consultas. */
    List<PrecioProducto> findByProductoIdInAndEstacionIdIsNullAndVigenteHastaIsNull(Collection<Integer> productoIds);

    /** Los precios vigentes propios de una estación (los que publica ms-precios), de varios productos a la vez. */
    List<PrecioProducto> findByProductoIdInAndEstacionIdAndVigenteHastaIsNull(Collection<Integer> productoIds,
            Short estacionId);

    List<PrecioProducto> findByProductoIdOrderByVigenteDesdeDesc(Integer productoId);

    /** Historial de toda la empresa (sin estación), del más reciente al más antiguo. */
    List<PrecioProducto> findByProductoIdAndEstacionIdIsNullOrderByVigenteDesdeDesc(Integer productoId);

    /** Historial de una estación, del más reciente al más antiguo. */
    List<PrecioProducto> findByProductoIdAndEstacionIdOrderByVigenteDesdeDesc(Integer productoId, Short estacionId);

    /** Todos los vigentes de un producto: el de cada estación que tiene el suyo y el de la empresa. */
    List<PrecioProducto> findByProductoIdAndVigenteHastaIsNull(Integer productoId);

    /** Tras restaurar la base de ms-precios: ninguna versión guardada puede quedar por encima de la que él informa. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE PrecioProducto p SET p.versionPrecios = :tope WHERE p.versionPrecios > :tope")
    int bajarVersionesPor(long tope);

    long countByProductoIdAndVigenteHastaIsNull(Integer productoId);

    /** Los precios que rigen en un instante para una estación: el suyo y el de toda la empresa (GRIFO-38). */
    @Query("""
            SELECT p FROM PrecioProducto p
            WHERE p.producto.id = :productoId AND p.vigenteDesde <= :instante
              AND (p.vigenteHasta IS NULL OR p.vigenteHasta > :instante)
              AND (p.estacionId = :estacionId OR p.estacionId IS NULL)""")
    List<PrecioProducto> candidatosEn(Integer productoId, Short estacionId, OffsetDateTime instante);

    /** El precio que regía en un instante: el de la estación si existe; si no, el de toda la empresa. */
    default Optional<PrecioProducto> buscarVigenteEn(Integer productoId, Short estacionId, OffsetDateTime instante) {
        return candidatosEn(productoId, estacionId, instante).stream().min(PrecioProductoRepository::primeroElDeLaEstacion);
    }

    @Query("""
            SELECT p FROM PrecioProducto p
            WHERE p.producto.id IN :productoIds AND p.vigenteHasta IS NULL
              AND (p.estacionId = :estacionId OR p.estacionId IS NULL)""")
    List<PrecioProducto> vigentesCandidatos(Collection<Integer> productoIds, Short estacionId);

    /** Los precios vigentes de una estación, uno por producto: el de la estación o, si no tiene, el de la empresa. */
    default List<PrecioProducto> vigentesDeEstacion(Collection<Integer> productoIds, Short estacionId) {
        if (productoIds.isEmpty()) {
            return List.of();
        }
        return vigentesCandidatos(productoIds, estacionId).stream()
                .collect(java.util.stream.Collectors.toMap(p -> p.getProducto().getId(), p -> p,
                        (a, b) -> primeroElDeLaEstacion(a, b) <= 0 ? a : b))
                .values().stream().toList();
    }

    private static int primeroElDeLaEstacion(PrecioProducto a, PrecioProducto b) {
        return Boolean.compare(a.getEstacionId() == null, b.getEstacionId() == null);
    }
}
