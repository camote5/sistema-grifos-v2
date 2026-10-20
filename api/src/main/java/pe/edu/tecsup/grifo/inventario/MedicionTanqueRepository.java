package pe.edu.tecsup.grifo.inventario;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MedicionTanqueRepository extends JpaRepository<MedicionTanque, Long> {

    List<MedicionTanque> findByFechaHoraGreaterThanEqualAndFechaHoraLessThanOrderByFechaHoraDesc(
            OffsetDateTime desde, OffsetDateTime hasta);

    /** Las dos últimas mediciones hasta un instante: la última y la que abre el periodo. */
    List<MedicionTanque> findTop2ByTanqueIdAndFechaHoraLessThanEqualOrderByFechaHoraDescIdDesc(Integer tanqueId,
            OffsetDateTime hasta);
}
