package pe.edu.tecsup.grifo.credito;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface HistorialLineaRepository extends JpaRepository<HistorialLinea, Integer> {

    /** Del más reciente al más antiguo. */
    @Query("SELECT h FROM HistorialLinea h WHERE h.cliente.id = :clienteId ORDER BY h.en DESC, h.id DESC")
    List<HistorialLinea> deCliente(Integer clienteId);
}
