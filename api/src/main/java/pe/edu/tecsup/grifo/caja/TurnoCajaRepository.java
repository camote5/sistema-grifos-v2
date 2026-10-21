package pe.edu.tecsup.grifo.caja;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface TurnoCajaRepository extends JpaRepository<TurnoCaja, Integer> {

    @Query("SELECT c FROM TurnoCaja c WHERE c.operador.id = :operadorId AND c.estado = 'ABIERTO'")
    Optional<TurnoCaja> abiertaDe(Integer operadorId);

    /**
     * La caja abierta del operador, bloqueada. La venta y el cierre la bloquean: así una venta no
     * entra en una caja que el administrador está cerrando.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM TurnoCaja c WHERE c.operador.id = :operadorId AND c.estado = 'ABIERTO'")
    Optional<TurnoCaja> abiertaParaVender(Integer operadorId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM TurnoCaja c WHERE c.id = :id")
    Optional<TurnoCaja> paraCerrar(Integer id);

    /** Filtros opcionales. El cast de la fecha es necesario: sin él, PostgreSQL no sabe su tipo. */
    @Query("""
            SELECT c FROM TurnoCaja c JOIN FETCH c.operador JOIN FETCH c.estacion JOIN FETCH c.turno
            WHERE (cast(:fecha as LocalDate) IS NULL OR c.fecha = :fecha)
              AND (:estado IS NULL OR c.estado = :estado)
              AND (:estacionId IS NULL OR c.estacion.id = :estacionId)
              AND (:operadorId IS NULL OR c.operador.id = :operadorId)
            ORDER BY c.abiertoEn DESC""")
    List<TurnoCaja> buscar(LocalDate fecha, String estado, Short estacionId, Integer operadorId);
}
