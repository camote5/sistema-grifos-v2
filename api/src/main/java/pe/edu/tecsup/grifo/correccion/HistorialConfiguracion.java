package pe.edu.tecsup.grifo.correccion;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Historial de cambios de la configuración (docs/v2/backend.md, 4.11): quién creó, modificó o
 * eliminó una isla, surtidor, manguera, tanque o combustible, cuándo y con qué datos antes y después.
 * Se escribe en la misma transacción que el cambio: si el cambio falla, no queda rastro falso.
 */
@Service
public class HistorialConfiguracion {

    public static final String CREAR = "CREAR";
    public static final String MODIFICAR = "MODIFICAR";
    public static final String ELIMINAR = "ELIMINAR";
    /** Cambios de la programación del personal (4.14): fuera del listado general. */
    public static final String PROGRAMA = "PROGRAMA";

    public record Cambio(Long id, OffsetDateTime fechaHora, String usuario, String entidad, Integer entidadId,
            String accion, String descripcion, JsonNode antes, JsonNode despues) {
    }

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public HistorialConfiguracion(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /** antes es null al crear; despues, al eliminar. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrar(Integer usuarioId, String entidad, Number entidadId, String accion, String descripcion,
            Map<String, Object> antes, Map<String, Object> despues) {
        jdbc.update("""
                INSERT INTO historial_configuracion (usuario_id, entidad, entidad_id, accion, descripcion, antes, despues)
                VALUES (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb)""", usuarioId, entidad, entidadId.intValue(), accion,
                descripcion, antes == null ? null : json.writeValueAsString(antes),
                despues == null ? null : json.writeValueAsString(despues));
    }

    /** Registra una modificación solo si algo cambió de verdad. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void registrarSiCambio(Integer usuarioId, String entidad, Number entidadId, String descripcion,
            Map<String, Object> antes, Map<String, Object> despues) {
        if (!antes.equals(despues)) {
            registrar(usuarioId, entidad, entidadId, MODIFICAR, descripcion, antes, despues);
        }
    }

    /** Lo más reciente primero; entidad y entidadId son filtros opcionales. */
    @Transactional(readOnly = true)
    public List<Cambio> listar(String entidad, Integer entidadId, int limite) {
        return jdbc.query("""
                SELECT h.id, h.fecha_hora, u.username, h.entidad, h.entidad_id, h.accion, h.descripcion,
                       h.antes::text AS antes, h.despues::text AS despues
                FROM historial_configuracion h JOIN usuario u ON u.id = h.usuario_id
                WHERE (?::varchar IS NULL AND h.entidad <> 'PROGRAMA' OR h.entidad = ?)
                  AND (?::integer IS NULL OR h.entidad_id = ?)
                ORDER BY h.fecha_hora DESC, h.id DESC
                LIMIT ?""", (rs, n) -> new Cambio(rs.getLong("id"),
                Fechas.enPeru(rs.getObject("fecha_hora", OffsetDateTime.class)), rs.getString("username"),
                rs.getString("entidad"), rs.getInt("entidad_id"), rs.getString("accion"), rs.getString("descripcion"),
                leer(rs.getString("antes")), leer(rs.getString("despues"))),
                entidad, entidad, entidadId, entidadId, limite);
    }

    private JsonNode leer(String texto) {
        return texto == null ? null : json.readTree(texto);
    }
}
