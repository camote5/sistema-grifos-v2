package pe.edu.tecsup.grifo.lectura;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LecturaContometroRepository extends JpaRepository<LecturaContometro, Integer> {

    boolean existsByMangueraIdAndFechaAndTurnoId(Integer mangueraId, LocalDate fecha, Short turnoId);

    List<LecturaContometro> findByFechaOrderByTurnoIdAscMangueraIdAsc(LocalDate fecha);
}
