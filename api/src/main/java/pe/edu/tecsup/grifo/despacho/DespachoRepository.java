package pe.edu.tecsup.grifo.despacho;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface DespachoRepository extends JpaRepository<Despacho, Long> {

    Optional<Despacho> findByUuidDispositivo(UUID uuidDispositivo);

    List<Despacho> findByFechaHoraGreaterThanEqualAndFechaHoraLessThanOrderByFechaHoraDesc(OffsetDateTime desde,
            OffsetDateTime hasta);
}
