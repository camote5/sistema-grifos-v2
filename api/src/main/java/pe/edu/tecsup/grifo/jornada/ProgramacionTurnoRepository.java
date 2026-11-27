package pe.edu.tecsup.grifo.jornada;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ProgramacionTurnoRepository extends JpaRepository<ProgramacionTurno, Integer> {

    Optional<ProgramacionTurno> findByTrabajadorIdAndFecha(Integer trabajadorId, LocalDate fecha);

    @Query("SELECT p FROM ProgramacionTurno p JOIN FETCH p.turno WHERE p.fecha BETWEEN :desde AND :hasta ORDER BY p.fecha")
    List<ProgramacionTurno> entre(LocalDate desde, LocalDate hasta);

    @Query("SELECT p FROM ProgramacionTurno p JOIN FETCH p.turno WHERE p.trabajador.id = :trabajadorId "
            + "AND p.fecha BETWEEN :desde AND :hasta ORDER BY p.fecha")
    List<ProgramacionTurno> deTrabajador(Integer trabajadorId, LocalDate desde, LocalDate hasta);
}
