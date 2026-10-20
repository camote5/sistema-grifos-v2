package pe.edu.tecsup.grifo.lectura;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface LecturaContometroRepository extends JpaRepository<LecturaContometro, Integer> {

    boolean existsByMangueraIdAndFechaAndTurnoId(Integer mangueraId, LocalDate fecha, Short turnoId);

    List<LecturaContometro> findByFechaOrderByTurnoIdAscMangueraIdAsc(LocalDate fecha);

    /** Lecturas de la manguera antes de (fecha, turno), de la más reciente a la más antigua (GRIFO-33). */
    @Query("""
            SELECT l FROM LecturaContometro l
            WHERE l.manguera.id = :mangueraId
              AND (l.fecha < :fecha OR (l.fecha = :fecha AND l.turno.id < :turnoId))
            ORDER BY l.fecha DESC, l.turno.id DESC""")
    List<LecturaContometro> buscarAnteriores(Integer mangueraId, LocalDate fecha, Short turnoId, Limit limite);

    /** Lecturas de la manguera después de (fecha, turno), de la más cercana a la más lejana (GRIFO-33). */
    @Query("""
            SELECT l FROM LecturaContometro l
            WHERE l.manguera.id = :mangueraId
              AND (l.fecha > :fecha OR (l.fecha = :fecha AND l.turno.id > :turnoId))
            ORDER BY l.fecha ASC, l.turno.id ASC""")
    List<LecturaContometro> buscarSiguientes(Integer mangueraId, LocalDate fecha, Short turnoId, Limit limite);
}
