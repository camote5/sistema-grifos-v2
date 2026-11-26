package pe.edu.tecsup.grifo.precios.precio;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CalculoRepository extends JpaRepository<Calculo, Long> {

    boolean existsByListaIdAndSedeIdAndProductoId(Long listaId, Long sedeId, Long productoId);

    /** El cálculo más reciente de la lista para la sede y el combustible (puede ser un recálculo). */
    Optional<Calculo> findFirstByListaIdAndSedeIdAndProductoIdOrderByIdDesc(Long listaId, Long sedeId, Long productoId);

    @Query("select c from Calculo c where c.resultado = 'PENDIENTE' and c.vigenteDesde <= :ahora "
            + "order by c.vigenteDesde, c.id")
    List<Calculo> pendientesHasta(@Param("ahora") OffsetDateTime ahora);
}
