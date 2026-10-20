package pe.edu.tecsup.grifo.caja;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MovimientoCajaRepository extends JpaRepository<MovimientoCaja, Integer> {

    List<MovimientoCaja> findByCajaIdOrderByFechaHora(Integer cajaId);
}
