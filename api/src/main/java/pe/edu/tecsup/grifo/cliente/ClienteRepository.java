package pe.edu.tecsup.grifo.cliente;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface ClienteRepository extends JpaRepository<Cliente, Integer> {

    boolean existsByRuc(String ruc);

    Optional<Cliente> findByRuc(String ruc);

    /** Bloquea la fila: dos ventas a crédito simultáneas no pueden pasar juntas el límite. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM Cliente c WHERE c.id = :id")
    Optional<Cliente> paraActualizar(Integer id);

    /** Solo los ids: quien los recorre carga cada cliente con su bloqueo, nunca antes (el corte mensual). */
    @Query("SELECT c.id FROM Cliente c WHERE c.activo = true AND c.estadoLinea = 'ACTIVA' ORDER BY c.id")
    List<Integer> idsConLineaActiva();

    /**
     * Clientes cuyo RUC empieza con el filtro o cuya razón social lo contiene (el filtro llega en minúsculas;
     * vacío coincide con todos), después del cursor: razón social ascendente y, a igual razón, id ascendente.
     * La comparación y el orden son de la base, para que el cursor y el orden usen la misma collation.
     */
    @Query("""
            SELECT c FROM Cliente c
            WHERE (locate(:filtro, c.ruc) = 1 OR locate(:filtro, lower(c.razonSocial)) > 0)
              AND (c.razonSocial > :despuesDeRazon OR (c.razonSocial = :despuesDeRazon AND c.id > :despuesDeId))
            ORDER BY c.razonSocial, c.id""")
    List<Cliente> buscar(String filtro, String despuesDeRazon, Integer despuesDeId, Limit limite);
}
