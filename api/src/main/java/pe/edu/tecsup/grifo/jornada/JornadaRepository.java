package pe.edu.tecsup.grifo.jornada;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface JornadaRepository extends JpaRepository<Jornada, Integer> {

    /** La jornada abierta del trabajador, bloqueada para sumarle una sesión o cerrarla sin carreras. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM Jornada j WHERE j.trabajador.id = :trabajadorId AND j.estado = 'ABIERTA'")
    Optional<Jornada> abiertaDe(Integer trabajadorId);

    @Query("SELECT j FROM Jornada j JOIN FETCH j.turno WHERE j.trabajador.id = :trabajadorId AND j.estado = 'ABIERTA'")
    Optional<Jornada> abiertaParaLeer(Integer trabajadorId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT j FROM Jornada j WHERE j.estado = 'ABIERTA' ORDER BY j.id")
    List<Jornada> abiertas();

    @Query("SELECT j FROM Jornada j JOIN FETCH j.turno WHERE j.fecha BETWEEN :desde AND :hasta ORDER BY j.entrada")
    List<Jornada> entre(LocalDate desde, LocalDate hasta);

    @Query("SELECT j FROM Jornada j JOIN FETCH j.turno WHERE j.trabajador.id = :trabajadorId "
            + "AND j.fecha BETWEEN :desde AND :hasta ORDER BY j.entrada")
    List<Jornada> deTrabajador(Integer trabajadorId, LocalDate desde, LocalDate hasta);

    boolean existsByTrabajadorIdAndFecha(Integer trabajadorId, LocalDate fecha);

    /** Si el turno programado que empieza a esa hora ya tiene una jornada (ya se trabajó). */
    boolean existsByTrabajadorIdAndProgramadoInicio(Integer trabajadorId, OffsetDateTime programadoInicio);
}
