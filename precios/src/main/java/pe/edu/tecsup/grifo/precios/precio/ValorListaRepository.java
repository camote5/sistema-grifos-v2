package pe.edu.tecsup.grifo.precios.precio;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ValorListaRepository extends JpaRepository<ValorListaEntidad, Long> {

    List<ValorListaEntidad> findByListaId(Long listaId);
}
