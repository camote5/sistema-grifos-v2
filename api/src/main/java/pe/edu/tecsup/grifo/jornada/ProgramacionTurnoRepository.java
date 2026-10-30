package pe.edu.tecsup.grifo.jornada;

import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProgramacionTurnoRepository extends JpaRepository<ProgramacionTurno, Integer> {

    Optional<ProgramacionTurno> findByTrabajadorIdAndFecha(Integer trabajadorId, LocalDate fecha);
}
