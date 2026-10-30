package pe.edu.tecsup.grifo.terminal;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface SesionTerminalRepository extends JpaRepository<SesionTerminal, Long> {

    /** La sesión abierta del usuario, bloqueada para cerrarla sin carreras con otro inicio de sesión. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SesionTerminal s WHERE s.usuario.id = :usuarioId AND s.fin IS NULL")
    Optional<SesionTerminal> abiertaDe(Integer usuarioId);

    /** Sesiones que se cruzan con el periodo [desde, hasta), con filtros opcionales. */
    @Query("""
            SELECT s FROM SesionTerminal s JOIN FETCH s.terminal t JOIN FETCH s.usuario u
            WHERE s.inicio < :hasta AND (s.fin IS NULL OR s.fin >= :desde)
              AND (:usuarioId IS NULL OR u.id = :usuarioId)
              AND (:terminalId IS NULL OR t.id = :terminalId)
              AND (:estacionId IS NULL OR t.estacion.id = :estacionId)
            ORDER BY s.inicio DESC""")
    List<SesionTerminal> buscar(OffsetDateTime desde, OffsetDateTime hasta, Integer usuarioId, Integer terminalId,
            Short estacionId);

    /** La sesión abierta del usuario, solo para leer. */
    @Query("SELECT s FROM SesionTerminal s JOIN FETCH s.terminal WHERE s.usuario.id = :usuarioId AND s.fin IS NULL")
    Optional<SesionTerminal> abiertaParaLeer(Integer usuarioId);

    /** Ingresos que esperan aprobación, del más antiguo al más reciente. */
    @Query("""
            SELECT s FROM SesionTerminal s JOIN FETCH s.terminal t JOIN FETCH s.usuario
            WHERE s.estado = 'PENDIENTE' AND s.fin IS NULL AND (:estacionId IS NULL OR t.estacion.id = :estacionId)
            ORDER BY s.inicio""")
    List<SesionTerminal> pendientes(Short estacionId);

    /** Las sesiones de una jornada (V16), de la primera a la última. */
    @Query("SELECT s FROM SesionTerminal s WHERE s.jornadaId = :jornadaId ORDER BY s.inicio")
    List<SesionTerminal> deJornada(Integer jornadaId);

    @Query("SELECT s FROM SesionTerminal s JOIN FETCH s.usuario WHERE s.terminal.id = :terminalId AND s.fin IS NULL")
    List<SesionTerminal> abiertasEn(Integer terminalId);
}
