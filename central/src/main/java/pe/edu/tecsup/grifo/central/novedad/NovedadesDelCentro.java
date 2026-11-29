package pe.edu.tecsup.grifo.central.novedad;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.central.comun.Fechas;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Las novedades de todas las sedes en el centro (docs/v2/backend.md 4.29): llegan en los lotes de cada celda y el dueño
 * las lista por el número del centro, con la misma forma que en una sede.
 */
@Service
public class NovedadesDelCentro {

    /** El mismo candado que la sede: los números se confirman en orden y despuesDe no se salta ninguno. */
    static final long CANDADO = 2_026_112_936L;

    private static final JsonMapper JSON = JsonMapper.builder().build();

    public record Novedad(long numero, String tipo, String sede, String sedeNombre, OffsetDateTime cuando,
            String autor, JsonNode datos) {
    }

    /** ultimo: el mayor número que existe (0 si no hay); total: cuántas hay después de despuesDe. Ambos con el filtro de sede. */
    public record Pagina(List<Novedad> novedades, long ultimo, long total) {
    }

    private final JdbcTemplate jdbc;

    public NovedadesDelCentro(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Anota la novedad {@code origenId} de la sede, dentro de la transacción del lote. Devuelve false si la fila no trae
     * tipo, cuando o datos (una sede de otra versión): se ignora sin tocar la base, así no aborta el lote. Recibirla
     * dos veces, o en las dos copias del centro a la vez, deja una sola.
     */
    @Transactional
    public boolean anotar(short sedeId, long origenId, ObjectNode datos) {
        JsonNode tipo = datos.get("tipo");
        JsonNode cuando = datos.get("cuando");
        JsonNode contenido = datos.get("datos");
        if (tipo == null || !tipo.isString() || tipo.asString().isBlank() || cuando == null || !cuando.isString()
                || contenido == null || !contenido.isObject()) {
            return false;
        }
        OffsetDateTime momento;
        try {
            momento = OffsetDateTime.parse(cuando.asString());
        } catch (DateTimeParseException e) {
            return false;
        }
        JsonNode autor = datos.get("autor");
        jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> {
        }, CANDADO);
        jdbc.update("""
                INSERT INTO novedad (sede_id, origen_id, tipo, cuando, autor, datos) VALUES (?, ?, ?, ?, ?, ?::jsonb)
                ON CONFLICT (sede_id, origen_id) DO NOTHING""", sedeId, origenId, tipo.asString(), momento,
                autor == null || !autor.isString() ? null : autor.asString(), contenido.toString());
        // el centro no tiene tareas programadas: se conservan 30 días borrando al anotar
        jdbc.update("DELETE FROM novedad WHERE cuando < now() - interval '30 days'");
        return true;
    }

    /**
     * Con despuesDe, las siguientes a ese número; sin él, las últimas. Siempre en orden ascendente. Sede: su código.
     * Lista, ultimo y total salen de una sola foto (REPEATABLE READ): una novedad confirmada en medio no entra en ultimo
     * sin la lista.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Pagina despuesDe(Long despuesDe, int limite, String sede) {
        String codigo = sede == null || sede.isBlank() ? null : sede.strip().toUpperCase(Locale.ROOT);
        String desde = " FROM novedad n JOIN sede s ON s.id = n.sede_id WHERE (?::text IS NULL OR s.codigo = ?)";
        List<Novedad> novedades = despuesDe == null
                ? jdbc.query("SELECT * FROM (SELECT n.*, s.codigo, s.nombre" + desde
                        + " ORDER BY n.numero DESC LIMIT ?) x ORDER BY numero", (rs, i) -> fila(rs), codigo, codigo, limite)
                : jdbc.query("SELECT n.*, s.codigo, s.nombre" + desde + " AND n.numero > ? ORDER BY n.numero LIMIT ?",
                        (rs, i) -> fila(rs), codigo, codigo, despuesDe, limite);
        long ultimo = jdbc.queryForObject("SELECT COALESCE(max(n.numero), 0)" + desde, Long.class, codigo, codigo);
        long total = jdbc.queryForObject("SELECT count(*)" + desde + " AND n.numero > ?", Long.class, codigo, codigo,
                despuesDe == null ? 0 : despuesDe);
        return new Pagina(novedades, ultimo, total);
    }

    private Novedad fila(ResultSet rs) throws SQLException {
        return new Novedad(rs.getLong("numero"), rs.getString("tipo"), rs.getString("codigo"), rs.getString("nombre"),
                Fechas.enLima(rs.getObject("cuando", OffsetDateTime.class)), rs.getString("autor"),
                JSON.readTree(rs.getString("datos")));
    }
}
