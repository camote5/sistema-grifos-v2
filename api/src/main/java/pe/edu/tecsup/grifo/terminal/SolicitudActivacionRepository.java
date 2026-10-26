package pe.edu.tecsup.grifo.terminal;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface SolicitudActivacionRepository extends JpaRepository<SolicitudActivacion, Long> {

    /** Las que esperan al administrador, de la más antigua a la más nueva. */
    @Query("SELECT s FROM SolicitudActivacion s WHERE s.estado = 'PENDIENTE' AND s.venceEn > :ahora ORDER BY s.creadaEn")
    List<SolicitudActivacion> pendientes(OffsetDateTime ahora);

    /** Las aprobadas sin usar de una terminal: aprobar otra para la misma terminal las anula. */
    @Query("SELECT s FROM SolicitudActivacion s WHERE s.terminal.id = :terminalId AND s.estado = 'APROBADA'")
    List<SolicitudActivacion> aprobadasDe(Integer terminalId);
}
