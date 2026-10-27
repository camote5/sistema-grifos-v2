package pe.edu.tecsup.grifo.correccion;

import jakarta.persistence.EntityManager;
import java.time.Duration;
import java.time.OffsetDateTime;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;

/**
 * Cuándo se puede corregir la configuración (docs/v2/backend.md, 4.11). Una isla, surtidor,
 * manguera, tanque o combustible mal registrado se modifica o elimina solo si se registró hace
 * menos del plazo (1 hora) y no tiene movimientos; eliminar exige además que no tenga nada
 * colgado (se borra de abajo hacia arriba: manguera, surtidor, isla). Pasado eso, solo se desactiva.
 * Activar o desactivar, el precio y los niveles del tanque no tienen esta restricción.
 */
@Component
public class Correcciones {

    /** Despachos y lecturas de las mangueras que cumplen la condición (?). */
    private static final String MOVIMIENTOS_DE_MANGUERAS = """
            EXISTS (SELECT 1 FROM despacho d JOIN manguera m ON m.id = d.manguera_id WHERE %1$s)
            OR EXISTS (SELECT 1 FROM lectura_contometro l JOIN manguera m ON m.id = l.manguera_id WHERE %1$s)""";

    private final JdbcTemplate jdbc;
    private final EntityManager entityManager;
    private final Duration plazo;

    public Correcciones(JdbcTemplate jdbc, EntityManager entityManager,
            @Value("${grifo.correccion.plazo:PT1H}") Duration plazo) {
        this.jdbc = jdbc;
        this.entityManager = entityManager;
        this.plazo = plazo;
    }

    // ---------- modificar: plazo y sin movimientos ----------

    public void puedeModificarIsla(Short id, String etiqueta, OffsetDateTime creadoEn) {
        verificar(etiqueta, creadoEn, existe(MOVIMIENTOS_DE_MANGUERAS.formatted(
                "m.surtidor_id IN (SELECT id FROM surtidor WHERE isla_id = ?)"), id, id)
                || existe("EXISTS (SELECT 1 FROM asignacion_isla WHERE isla_id = ?)", id));
    }

    public void puedeModificarSurtidor(Integer id, String etiqueta, OffsetDateTime creadoEn) {
        verificar(etiqueta, creadoEn, existe(MOVIMIENTOS_DE_MANGUERAS.formatted("m.surtidor_id = ?"), id, id));
    }

    public void puedeModificarManguera(Integer id, String etiqueta, OffsetDateTime creadoEn) {
        verificar(etiqueta, creadoEn, existe(MOVIMIENTOS_DE_MANGUERAS.formatted("m.id = ?"), id, id));
    }

    public void puedeModificarTanque(Integer id, String etiqueta, OffsetDateTime creadoEn) {
        verificar(etiqueta, creadoEn, movimientosDeTanques("= ?", id));
    }

    public void puedeModificarProducto(Integer id, String etiqueta, OffsetDateTime creadoEn) {
        verificar(etiqueta, creadoEn, existe("""
                EXISTS (SELECT 1 FROM venta_detalle WHERE producto_id = ?)
                OR EXISTS (SELECT 1 FROM orden_compra WHERE producto_id = ?)
                OR EXISTS (SELECT 1 FROM oferta_proveedor WHERE producto_id = ?)""", id, id, id)
                || movimientosDeTanques("IN (SELECT id FROM tanque WHERE producto_id = ?)", id));
    }

    // ---------- eliminar: lo anterior y sin nada colgado ----------

    public void puedeEliminarIsla(Short id, String etiqueta, OffsetDateTime creadoEn) {
        puedeModificarIsla(id, etiqueta, creadoEn);
        // Toda isla tiene su surtidor S1 (V15): lo que impide quitarla es que tenga mangueras.
        sinDependientes(etiqueta, "mangueras", "EXISTS (SELECT 1 FROM manguera m JOIN surtidor s ON s.id = m.surtidor_id "
                + "WHERE s.isla_id = ?)", id);
        sinDependientes(etiqueta, "terminales", "EXISTS (SELECT 1 FROM terminal WHERE isla_id = ?)", id);
    }

    /** Una isla numerada se quita con sus dos terminales, si nadie trabajó en ellas ni se activaron (V14). */
    public void puedeEliminarIslaNumerada(Short id, String etiqueta, OffsetDateTime creadoEn) {
        puedeModificarIsla(id, etiqueta, creadoEn);
        // Toda isla tiene su surtidor S1 (V15): lo que impide quitarla es que tenga mangueras.
        sinDependientes(etiqueta, "mangueras", "EXISTS (SELECT 1 FROM manguera m JOIN surtidor s ON s.id = m.surtidor_id "
                + "WHERE s.isla_id = ?)", id);
        sinDependientes(etiqueta, "terminales activadas o con sesiones", """
                EXISTS (SELECT 1 FROM terminal t WHERE t.isla_id = ? AND (t.credencial_hash IS NOT NULL
                    OR EXISTS (SELECT 1 FROM sesion_terminal s WHERE s.terminal_id = t.id)
                    OR EXISTS (SELECT 1 FROM solicitud_activacion a WHERE a.terminal_id = t.id)))""", id);
    }

    public void puedeEliminarSurtidor(Integer id, String etiqueta, OffsetDateTime creadoEn) {
        puedeModificarSurtidor(id, etiqueta, creadoEn);
        sinDependientes(etiqueta, "mangueras", "EXISTS (SELECT 1 FROM manguera WHERE surtidor_id = ?)", id);
    }

    public void puedeEliminarManguera(Integer id, String etiqueta, OffsetDateTime creadoEn) {
        puedeModificarManguera(id, etiqueta, creadoEn);
    }

    public void puedeEliminarTanque(Integer id, String etiqueta, OffsetDateTime creadoEn) {
        puedeModificarTanque(id, etiqueta, creadoEn);
        sinDependientes(etiqueta, "mangueras conectadas", "EXISTS (SELECT 1 FROM manguera WHERE tanque_id = ?)", id);
    }

    public void puedeEliminarProducto(Integer id, String etiqueta, OffsetDateTime creadoEn) {
        puedeModificarProducto(id, etiqueta, creadoEn);
        sinDependientes(etiqueta, "tanques", "EXISTS (SELECT 1 FROM tanque WHERE producto_id = ?)", id);
    }

    // ---------- reglas ----------

    private void verificar(String etiqueta, OffsetDateTime creadoEn, boolean conMovimientos) {
        if (conMovimientos) {
            throw new ReglaDeNegocioException(etiqueta + " ya tiene movimientos: solo se puede desactivar");
        }
        if (creadoEn.plus(plazo).isBefore(Fechas.ahora())) {
            throw new ReglaDeNegocioException(etiqueta + " se registró hace más de " + plazo.toMinutes()
                    + " minutos: solo se puede desactivar");
        }
    }

    private void sinDependientes(String etiqueta, String que, String condicion, Object id) {
        if (existe(condicion, id)) {
            throw new ReglaDeNegocioException(etiqueta + " tiene " + que + ": elimínalos primero");
        }
    }

    /** Mediciones, recepciones, alertas y despachos de los tanques que cumplen tanque_id {filtro}. */
    private boolean movimientosDeTanques(String filtro, Object id) {
        return existe("""
                EXISTS (SELECT 1 FROM medicion_tanque WHERE tanque_id %1$s)
                OR EXISTS (SELECT 1 FROM recepcion_cisterna WHERE tanque_id %1$s)
                OR EXISTS (SELECT 1 FROM alerta_tanque WHERE tanque_id %1$s)
                OR EXISTS (SELECT 1 FROM despacho WHERE tanque_id %1$s)
                OR EXISTS (SELECT 1 FROM lectura_contometro l JOIN manguera m ON m.id = l.manguera_id
                           WHERE m.tanque_id %1$s)""".formatted(filtro),
                id, id, id, id, id);
    }

    /** Antes de consultar por JDBC se envían a la base los cambios pendientes de la transacción. */
    private boolean existe(String condicion, Object... parametros) {
        entityManager.flush();
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT " + condicion, Boolean.class, parametros));
    }
}
