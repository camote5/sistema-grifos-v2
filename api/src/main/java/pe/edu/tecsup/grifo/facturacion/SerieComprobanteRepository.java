package pe.edu.tecsup.grifo.facturacion;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SerieComprobanteRepository extends JpaRepository<SerieComprobante, Short> {

    /** La serie activa de la estación para el tipo y la letra (F o B). */
    @Query("""
            SELECT s FROM SerieComprobante s
            WHERE s.estacion.id = :estacionId AND s.tipo = :tipo AND s.activa
              AND substring(s.serie, 1, 1) = :letra""")
    Optional<SerieComprobante> activa(Short estacionId, String tipo, String letra);

    List<SerieComprobante> findByEstacionIdOrderBySerie(Short estacionId);

    boolean existsBySerie(String serie);
}
