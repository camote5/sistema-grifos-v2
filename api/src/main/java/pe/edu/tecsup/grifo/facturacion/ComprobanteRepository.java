package pe.edu.tecsup.grifo.facturacion;

import jakarta.persistence.LockModeType;
import jakarta.persistence.QueryHint;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.QueryHints;

public interface ComprobanteRepository extends JpaRepository<Comprobante, Long> {

    /** El comprobante vigente (factura o boleta no rechazada) de una venta. */
    @Query("""
            SELECT c FROM Comprobante c
            WHERE c.venta.id = :ventaId AND c.tipo IN ('01', '03') AND c.estado <> 'RECHAZADO'""")
    Optional<Comprobante> vigenteDeVenta(Long ventaId);

    @Query("SELECT c FROM Comprobante c WHERE c.serie = :serie AND c.numero = :numero ORDER BY c.id DESC")
    List<Comprobante> porNumero(String serie, Integer numero);

    @Query("SELECT c FROM Comprobante c WHERE c.venta.id = :ventaId ORDER BY c.id")
    List<Comprobante> deVenta(Long ventaId);

    /** Los comprobantes de varias ventas en una sola consulta (para listar sin una consulta por venta). */
    @Query("SELECT c FROM Comprobante c WHERE c.venta.id IN :ventaIds ORDER BY c.id")
    List<Comprobante> deVentas(Collection<Long> ventaIds);

    @Query("""
            SELECT c FROM Comprobante c
            WHERE c.referencia.id = :comprobanteId AND c.tipo = '07' AND c.estado <> 'RECHAZADO'""")
    Optional<Comprobante> notaDeCreditoDe(Long comprobanteId);

    @Query("""
            SELECT c FROM Comprobante c JOIN FETCH c.serieComprobante s
            WHERE c.fechaEmision >= :desde AND c.fechaEmision < :hasta
              AND (:estado IS NULL OR c.estado = :estado)
              AND (:tipo IS NULL OR c.tipo = :tipo)
              AND (:estacionId IS NULL OR s.estacion.id = :estacionId)
              AND (:operadorId IS NULL OR c.venta.caja.operador.id = :operadorId)
              AND (c.fechaEmision < :antesDeFecha OR (c.fechaEmision = :antesDeFecha AND c.id < :antesDeId))
            ORDER BY c.fechaEmision DESC, c.id DESC""")
    List<Comprobante> buscar(OffsetDateTime desde, OffsetDateTime hasta, String estado, String tipo,
            Short estacionId, Integer operadorId, OffsetDateTime antesDeFecha, Long antesDeId, Limit limite);

    /**
     * El comprobante en cola, bloqueado para enviarlo. SKIP LOCKED: si otro proceso ya lo tomó, no
     * espera ni lo envía de nuevo; simplemente no lo encuentra.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @QueryHints(@QueryHint(name = "jakarta.persistence.lock.timeout", value = "-2"))
    @Query("SELECT c FROM Comprobante c WHERE c.id = :id AND c.estado IN ('PENDIENTE', 'ENVIADO')")
    Optional<Comprobante> paraEnviar(Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Comprobante c WHERE c.id = :id")
    Optional<Comprobante> paraActualizar(Long id);

    /** Los que están en cola y ya les toca intentar, los más antiguos primero. */
    @Query(value = """
            SELECT id FROM comprobante
            WHERE estado IN ('PENDIENTE', 'ENVIADO') AND proximo_intento <= clock_timestamp()
            ORDER BY proximo_intento LIMIT :limite""", nativeQuery = true)
    List<Long> enColaParaIntentar(int limite);
}
