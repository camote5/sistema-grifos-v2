package pe.edu.tecsup.grifo.terminal;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface SolicitudActivacionRepository extends JpaRepository<SolicitudActivacion, Long> {

    /** Bloqueada para resolverla o canjearla: un doble clic o dos pedidos a la vez se atienden de a uno. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SolicitudActivacion s WHERE s.id = :id")
    Optional<SolicitudActivacion> paraActualizar(Long id);

    /** Las que esperan al administrador, de la más antigua a la más nueva. */
    @Query("SELECT s FROM SolicitudActivacion s WHERE s.estado = 'PENDIENTE' AND s.venceEn > :ahora ORDER BY s.creadaEn")
    List<SolicitudActivacion> pendientes(OffsetDateTime ahora);

    @Query("SELECT count(s) FROM SolicitudActivacion s WHERE s.estado = 'PENDIENTE' AND s.venceEn > :ahora")
    long contarPendientes(OffsetDateTime ahora);

    /** Las aprobadas sin usar de una terminal: aprobar otra para la misma terminal las anula. */
    @Query("SELECT s FROM SolicitudActivacion s WHERE s.terminal.id = :terminalId AND s.estado = 'APROBADA'")
    List<SolicitudActivacion> aprobadasDe(Integer terminalId);

    /** Los equipos que tuvo una terminal (solicitudes canjeadas), del más reciente al más antiguo. */
    @Query("SELECT s FROM SolicitudActivacion s WHERE s.terminal.id = :terminalId AND s.estado = 'USADA' ORDER BY s.id DESC")
    List<SolicitudActivacion> usadasDe(Integer terminalId);
}
