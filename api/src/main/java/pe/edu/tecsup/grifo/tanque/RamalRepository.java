package pe.edu.tecsup.grifo.tanque;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RamalRepository extends JpaRepository<Ramal, Integer> {

    List<Ramal> findByTanqueIdOrderByNumero(Integer tanqueId);

    /** Último número usado por el combustible en la estación, retirados incluidos (0 si no hay). */
    @Query("SELECT COALESCE(MAX(r.numero), 0) FROM Ramal r WHERE r.estacionId = ?1 AND r.tanque.producto.id = ?2")
    int maxNumero(Short estacionId, Integer productoId);
}
