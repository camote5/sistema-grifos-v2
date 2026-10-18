package pe.edu.tecsup.grifo.recepcion;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RecepcionCisternaRepository extends JpaRepository<RecepcionCisterna, Integer> {

    boolean existsByTanqueIdAndGuiaRemision(Integer tanqueId, String guiaRemision);

    List<RecepcionCisterna> findByFechaHoraGreaterThanEqualAndFechaHoraLessThanOrderByFechaHoraDesc(
            OffsetDateTime desde, OffsetDateTime hasta);
}
