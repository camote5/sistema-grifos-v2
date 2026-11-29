package pe.edu.tecsup.grifo.venta;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface VentaRepository extends JpaRepository<Venta, Long> {

    Optional<Venta> findByUuid(UUID uuid);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT v FROM Venta v WHERE v.id = :id")
    Optional<Venta> paraActualizar(Long id);

    /** Las ventas no anuladas de una caja desde un instante, la más reciente primero. */
    @Query("""
            SELECT v FROM Venta v
            WHERE v.caja.id = :cajaId AND v.estado <> 'ANULADA' AND v.fechaHora >= :desde
            ORDER BY v.fechaHora DESC, v.id DESC""")
    List<Venta> recientesDeCaja(Integer cajaId, OffsetDateTime desde);

    @Query("""
            SELECT v FROM Venta v JOIN FETCH v.caja c JOIN FETCH c.operador o JOIN FETCH o.rol
            LEFT JOIN FETCH o.trabajador JOIN FETCH c.estacion JOIN FETCH v.terminal t
            WHERE v.fechaHora >= :desde AND v.fechaHora < :hasta
              AND (:cajaId IS NULL OR c.id = :cajaId)
              AND (:estacionId IS NULL OR c.estacion.id = :estacionId)
              AND (:operadorId IS NULL OR c.operador.id = :operadorId)
              AND (v.fechaHora < :antesDeFecha OR (v.fechaHora = :antesDeFecha AND v.id < :antesDeId))
            ORDER BY v.fechaHora DESC, v.id DESC""")
    List<Venta> buscar(OffsetDateTime desde, OffsetDateTime hasta, Integer cajaId, Short estacionId,
            Integer operadorId, OffsetDateTime antesDeFecha, Long antesDeId, Limit limite);

    /**
     * Carga el detalle de varias ventas ya leídas, con el despacho, la manguera, la isla y el producto de cada
     * ítem, en una sola consulta. Se usa solo por su efecto: deja llenas las colecciones de esas ventas.
     */
    @Query("""
            SELECT DISTINCT v FROM Venta v JOIN FETCH v.detalles d LEFT JOIN FETCH d.despacho de
            LEFT JOIN FETCH de.manguera m LEFT JOIN FETCH m.surtidor s LEFT JOIN FETCH s.isla JOIN FETCH d.producto
            WHERE v.id IN :ventaIds""")
    List<Venta> conDetalle(Collection<Long> ventaIds);
}
