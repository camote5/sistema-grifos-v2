package pe.edu.tecsup.grifo.central.sede;

import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrdenRepository extends JpaRepository<Orden, Long> {

    /** Las que la celda todavía no confirmó, en el orden en que se dieron. */
    List<Orden> findBySedeAndConfirmadaEnIsNullOrderById(Sede sede);

    List<Orden> findBySedeAndIdInAndConfirmadaEnIsNull(Sede sede, List<Long> ids);

    long countBySedeAndConfirmadaEnIsNull(Sede sede);

    List<Orden> findBySedeOrderByIdDesc(Sede sede, Limit limite);
}
