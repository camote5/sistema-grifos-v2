package pe.edu.tecsup.grifo.credito;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface DocumentoAdjuntoRepository extends JpaRepository<DocumentoAdjunto, Integer> {

    @Query("SELECT d FROM DocumentoAdjunto d WHERE d.pago.id = :pagoId ORDER BY d.id")
    List<DocumentoAdjunto> dePago(Integer pagoId);

    @Query("SELECT d FROM DocumentoAdjunto d WHERE d.devolucion.id = :devolucionId ORDER BY d.id")
    List<DocumentoAdjunto> deDevolucion(Integer devolucionId);
}
