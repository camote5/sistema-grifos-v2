package pe.edu.tecsup.grifo.venta;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface VentaRepository extends JpaRepository<Venta, Long> {

    Optional<Venta> findByUuid(UUID uuid);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Venta v WHERE v.id = :id")
    Optional<Venta> paraActualizar(Long id);

    @Query("""
            SELECT v FROM Venta v JOIN FETCH v.caja c JOIN FETCH c.operador JOIN FETCH v.terminal t
            WHERE v.fechaHora >= :desde AND v.fechaHora < :hasta
              AND (:cajaId IS NULL OR c.id = :cajaId)
              AND (:estacionId IS NULL OR c.estacion.id = :estacionId)
              AND (:operadorId IS NULL OR c.operador.id = :operadorId)
            ORDER BY v.fechaHora DESC, v.id DESC""")
    List<Venta> buscar(OffsetDateTime desde, OffsetDateTime hasta, Integer cajaId, Short estacionId,
            Integer operadorId);
}
