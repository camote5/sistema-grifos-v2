package pe.edu.tecsup.grifo.isla;

import org.springframework.data.jpa.repository.JpaRepository;

public interface MangueraRepository extends JpaRepository<Manguera, Integer> {

    boolean existsBySurtidorIdAndNumero(Integer surtidorId, Short numero);
}
