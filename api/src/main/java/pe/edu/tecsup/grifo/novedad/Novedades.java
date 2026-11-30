package pe.edu.tecsup.grifo.novedad;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.tecsup.grifo.aviso.AvisosEnVivo;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.estacion.ModoCelda;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Las novedades de la sede (docs/v2/backend.md 4.29): las anota y las lista por número. Cada una se anota en su propia
 * transacción, después del commit de la operación que la origina.
 */
@Service
public class Novedades {

    /** Candado de las inserciones: los números se confirman en orden y despuesDe no se salta ninguno. */
    static final long CANDADO = 2_026_112_936L;

    private static final Logger LOG = LoggerFactory.getLogger(Novedades.class);

    public record Novedad(long numero, String tipo, String sede, String sedeNombre, OffsetDateTime cuando,
            String autor, JsonNode datos) {
    }

    /** ultimo: el mayor número que existe (0 si no hay); total: cuántas hay después de despuesDe. */
    public record Pagina(List<Novedad> novedades, long ultimo, long total) {
    }

    private final JdbcTemplate jdbc;
    private final JsonMapper json;
    private final AvisosEnVivo avisos;
    private final ModoCelda celda;
    private final TransactionTemplate propia;

    public Novedades(JdbcTemplate jdbc, JsonMapper json, AvisosEnVivo avisos, ModoCelda celda,
            PlatformTransactionManager tx) {
        this.jdbc = jdbc;
        this.json = json;
        this.avisos = avisos;
        this.celda = celda;
        this.propia = new TransactionTemplate(tx);
        this.propia.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Devuelve false si ya existía una con esa clave. Tras confirmarla, avisa en vivo a los administradores. */
    public boolean anotar(String tipo, String autor, String clave, Map<String, Object> datos) {
        String texto = json.writeValueAsString(datos);
        String quien = autor == null ? null : autor.toLowerCase(Locale.ROOT);
        Long numero = propia.execute(estado -> {
            jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> {
            }, CANDADO);
            List<Long> ids = jdbc.queryForList("""
                    INSERT INTO novedad (tipo, cuando, autor, clave, datos) VALUES (?, ?, ?, ?, ?::jsonb)
                    ON CONFLICT (clave) DO NOTHING RETURNING id""", Long.class, tipo, Fechas.ahora(), quien, clave,
                    texto);
            return ids.isEmpty() ? null : ids.getFirst();
        });
        if (numero == null) {
            return false;
        }
        avisos.avisarNovedad(numero);
        return true;
    }

    /**
     * Con despuesDe, las siguientes a ese número; sin él, las últimas. Siempre en orden ascendente. Lista, ultimo y
     * total salen de una sola foto (REPEATABLE READ): una novedad confirmada en medio no entra en ultimo sin la lista.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Pagina despuesDe(Long despuesDe, int limite) {
        String sede = celda.activo() ? celda.codigo() : null;
        String sedeNombre = sede == null ? null : jdbc.queryForList("SELECT nombre FROM estacion WHERE codigo = ?",
                String.class, sede).stream().findFirst().orElse(null);
        List<Novedad> novedades = despuesDe == null
                ? jdbc.query("SELECT * FROM (SELECT * FROM novedad ORDER BY id DESC LIMIT ?) n ORDER BY id",
                        (rs, i) -> fila(rs, sede, sedeNombre), limite)
                : jdbc.query("SELECT * FROM novedad WHERE id > ? ORDER BY id LIMIT ?",
                        (rs, i) -> fila(rs, sede, sedeNombre), despuesDe, limite);
        long ultimo = jdbc.queryForObject("SELECT COALESCE(max(id), 0) FROM novedad", Long.class);
        long total = jdbc.queryForObject("SELECT count(*) FROM novedad WHERE id > ?", Long.class,
                despuesDe == null ? 0 : despuesDe);
        return new Pagina(novedades, ultimo, total);
    }

    /** Los tanques de los que salieron los despachos de una venta. */
    List<Integer> tanquesDeLaVenta(Long ventaId) {
        return jdbc.queryForList("""
                SELECT DISTINCT d.tanque_id FROM venta_detalle v JOIN despacho d ON d.id = v.despacho_id
                WHERE v.venta_id = ?""", Integer.class, ventaId);
    }

    /** La última recepción de cisterna del tanque (0 si no tiene): la que arma el aviso de tanque sin stock. */
    int ultimaRecepcion(Integer tanqueId) {
        return jdbc.queryForObject("SELECT COALESCE(max(id), 0) FROM recepcion_cisterna WHERE tanque_id = ?",
                Integer.class, tanqueId);
    }

    /** Una vez al día: se conservan 30 días. */
    @Scheduled(initialDelayString = "PT1M", fixedDelayString = "P1D")
    public int limpiar() {
        int borradas = jdbc.update("DELETE FROM novedad WHERE cuando < now() - interval '30 days'");
        if (borradas > 0) {
            LOG.info("Se borraron {} novedades de más de 30 días", borradas);
        }
        return borradas;
    }

    private Novedad fila(ResultSet rs, String sede, String sedeNombre) throws SQLException {
        return new Novedad(rs.getLong("id"), rs.getString("tipo"), sede, sedeNombre,
                Fechas.enPeru(rs.getObject("cuando", OffsetDateTime.class)), rs.getString("autor"),
                json.readTree(rs.getString("datos")));
    }
}
