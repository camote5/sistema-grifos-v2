package pe.edu.tecsup.grifo.precios.precio;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PrecioEmergenciaRepository extends JpaRepository<PrecioEmergencia, Long> {

    /** La emergencia en vigor de una sede y combustible (a lo más una: índice único parcial). */
    Optional<PrecioEmergencia> findBySedeIdAndProductoIdAndEstado(Long sedeId, Long productoId, String estado);
}
