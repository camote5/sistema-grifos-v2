package pe.edu.tecsup.grifo.precios.precio;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PrecioPublicadoRepository extends JpaRepository<PrecioPublicado, Long> {

    /** El vigente: la mayor versión cuya vigencia ya llegó. */
    Optional<PrecioPublicado> findFirstBySedeIdAndProductoIdAndVigenteDesdeLessThanEqualOrderByVersionDesc(
            Long sedeId, Long productoId, OffsetDateTime ahora);

    Optional<PrecioPublicado> findFirstBySedeIdAndProductoIdAndVigenteDesdeLessThanOrderByVersionDesc(
            Long sedeId, Long productoId, OffsetDateTime antesDe);

    List<PrecioPublicado> findBySedeIdAndProductoIdAndVigenteDesdeGreaterThanEqualAndVigenteDesdeLessThanOrderByVersion(
            Long sedeId, Long productoId, OffsetDateTime desde, OffsetDateTime hasta);
}
