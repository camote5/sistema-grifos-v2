package pe.edu.tecsup.grifo.inventario;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.inventario.dto.StockResponse;

/**
 * Stock por tanque (GRIFO-26): lo recibido de las cisternas menos lo despachado por las mangueras
 * conectadas al tanque. No se guarda en ninguna tabla; se calcula siempre a partir de los datos
 * base (docs/arquitectura.md, decisión 7), así nunca deja de cuadrar.
 */
@Service
public class StockService {

    private static final String CONSULTA = """
            SELECT t.id, t.estacion_id, t.codigo, p.nombre AS producto, p.unidad, t.activo, t.capacidad_gal,
                   t.nivel_minimo_gal, t.nivel_critico_gal,
                   COALESCE((SELECT SUM(r.volumen_gal) FROM recepcion_cisterna r
                             WHERE r.tanque_id = t.id AND r.fecha_hora <= ?), 0) AS recibido,
                   COALESCE((SELECT SUM(d.galones) FROM despacho d JOIN manguera m ON m.id = d.manguera_id
                             WHERE m.tanque_id = t.id AND d.fecha_hora <= ?), 0) AS despachado
            FROM tanque t JOIN producto p ON p.id = t.producto_id
            """;

    private final JdbcTemplate jdbc;

    public StockService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Stock actual de todos los tanques, ordenados por estación y código; estacionId opcional. */
    @Transactional(readOnly = true)
    public List<StockResponse> listar(boolean soloActivos, Short estacionId) {
        OffsetDateTime ahora = Fechas.ahora();
        String filtro = " WHERE (? OR t.activo) AND (?::smallint IS NULL OR t.estacion_id = ?)";
        return jdbc.query(CONSULTA + filtro + " ORDER BY t.estacion_id, t.codigo", StockService::fila,
                ahora, ahora, !soloActivos, estacionId, estacionId);
    }

    /** Stock actual de un tanque. */
    @Transactional(readOnly = true)
    public StockResponse calcularStock(Integer tanqueId) {
        return calcularStock(tanqueId, Fechas.ahora());
    }

    /** Stock teórico de un tanque en un instante dado: lo usan las mermas (GRIFO-27). */
    @Transactional(readOnly = true)
    public StockResponse calcularStock(Integer tanqueId, OffsetDateTime hasta) {
        return jdbc.query(CONSULTA + " WHERE t.id = ?", StockService::fila, hasta, hasta, tanqueId).stream()
                .findFirst()
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el tanque " + tanqueId));
    }

    private static StockResponse fila(ResultSet rs, int numero) throws SQLException {
        BigDecimal capacidad = rs.getBigDecimal("capacidad_gal");
        BigDecimal recibido = rs.getBigDecimal("recibido");
        BigDecimal despachado = rs.getBigDecimal("despachado");
        BigDecimal stock = recibido.subtract(despachado);
        String nivel = stock.compareTo(rs.getBigDecimal("nivel_critico_gal")) <= 0 ? "CRITICO"
                : stock.compareTo(rs.getBigDecimal("nivel_minimo_gal")) <= 0 ? "BAJO" : "NORMAL";
        BigDecimal porcentaje = stock.multiply(BigDecimal.valueOf(100)).divide(capacidad, 1, RoundingMode.HALF_UP);
        return new StockResponse(rs.getInt("id"), rs.getShort("estacion_id"), rs.getString("codigo"), rs.getString("producto"),
                rs.getBoolean("activo"), capacidad, recibido, despachado, stock, capacidad.subtract(stock),
                porcentaje, nivel, rs.getString("unidad"));
    }
}
