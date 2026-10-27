package pe.edu.tecsup.grifo.isla;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MangueraRepository extends JpaRepository<Manguera, Integer> {

    boolean existsBySurtidorIdAndNumero(Integer surtidorId, Short numero);

    /** La manguera activa que toma del ramal (a lo sumo una, por el índice manguera_ramal_activa). */
    Optional<Manguera> findFirstByRamalIdAndActivoTrue(Integer ramalId);

    List<Manguera> findByTanqueIdAndActivoTrueOrderById(Integer tanqueId);
}
