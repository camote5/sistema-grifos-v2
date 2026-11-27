package pe.edu.tecsup.grifo.trabajador;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ContratoRepository extends JpaRepository<Contrato, Integer> {

    /** Del más reciente al más antiguo. */
    @Query("SELECT c FROM Contrato c JOIN FETCH c.registradoPor WHERE c.trabajador.id = :trabajadorId "
            + "ORDER BY c.fechaInicio DESC")
    List<Contrato> deTrabajador(Integer trabajadorId);

    @Query("SELECT c FROM Contrato c JOIN FETCH c.registradoPor WHERE c.trabajador.id IN :trabajadores "
            + "ORDER BY c.fechaInicio DESC")
    List<Contrato> deTrabajadores(Collection<Integer> trabajadores);
}
