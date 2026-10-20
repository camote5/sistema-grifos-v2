package pe.edu.tecsup.grifo.analisis;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.analisis.dto.AnalisisDtos.AnalisisRequest;
import pe.edu.tecsup.grifo.analisis.dto.AnalisisDtos.AnalisisResponse;
import pe.edu.tecsup.grifo.analisis.dto.AnalisisDtos.Evidencia;
import pe.edu.tecsup.grifo.analisis.dto.AnalisisDtos.Hallazgo;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.reporte.Periodo;
import pe.edu.tecsup.grifo.reporte.ReporteService;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Análisis de IA (docs/v2/backend.md 4.9). La IA no escribe nada que no pueda comprobarse: antes
 * de guardar, Spring recalcula el reporte del mismo periodo y rechaza el análisis si
 * - una evidencia apunta a un campo que no existe o su valor no coincide, o
 * - el resumen menciona un monto o volumen (número con decimales) que no está en el reporte.
 * Así una cifra inventada nunca llega al dueño.
 */
@Service
public class AnalisisIaService {

    /** Montos y volúmenes en el texto: 1,234.50 o 165.00 o 12.5. Los enteros (conteos, fechas) no se revisan. */
    private static final Pattern DECIMAL = Pattern.compile("(?<![\\d.,])\\d{1,3}(?:,\\d{3})*\\.\\d+|(?<![\\d.,])\\d+\\.\\d+");
    private static final TypeReference<List<Hallazgo>> HALLAZGOS = new TypeReference<>() {
    };

    private final ReporteService reportes;
    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    public AnalisisIaService(ReporteService reportes, JdbcTemplate jdbc, JsonMapper json) {
        this.reportes = reportes;
        this.jdbc = jdbc;
        this.json = json;
    }

    @Transactional
    public AnalisisResponse registrar(AnalisisRequest solicitud, Sesion sesion) {
        Periodo periodo = Periodo.de(solicitud.tipoPeriodo(), solicitud.periodo());
        JsonNode reporte = json.valueToTree(reportes.generar(periodo, solicitud.estacionId()));
        for (Hallazgo hallazgo : solicitud.hallazgos()) {
            for (Evidencia evidencia : hallazgo.evidencias()) {
                verificar(evidencia, reporte);
            }
        }
        verificarCifrasDelResumen(solicitud.resumen(), reporte);

        String hallazgos = json.writeValueAsString(solicitud.hallazgos());
        Short estacion = solicitud.estacionId();
        jdbc.update("""
                DELETE FROM analisis_ia WHERE tipo_periodo = ? AND periodo = ? AND COALESCE(estacion_id, 0) = ?""",
                periodo.tipo(), periodo.clave(), estacion == null ? 0 : estacion);
        Long id = jdbc.queryForObject("""
                INSERT INTO analisis_ia (tipo_periodo, periodo, estacion_id, resumen, hallazgos, modelo, creado_por)
                VALUES (?, ?, ?, ?, ?::jsonb, ?, ?) RETURNING id""", Long.class, periodo.tipo(), periodo.clave(),
                estacion, solicitud.resumen().trim(), hallazgos, solicitud.modelo().trim(), sesion.usuarioId());
        return buscar(id);
    }

    @Transactional(readOnly = true)
    public List<AnalisisResponse> listar(String tipoPeriodo, String periodo, Short estacionId) {
        return jdbc.query("""
                SELECT * FROM analisis_ia
                WHERE (?::varchar IS NULL OR tipo_periodo = ?) AND (?::varchar IS NULL OR periodo = ?)
                  AND (?::smallint IS NULL OR estacion_id = ?)
                ORDER BY creado_en DESC LIMIT 100""", this::fila, tipoPeriodo, tipoPeriodo, periodo, periodo,
                estacionId, estacionId);
    }

    @Transactional(readOnly = true)
    public AnalisisResponse buscar(Long id) {
        return jdbc.query("SELECT * FROM analisis_ia WHERE id = ?", this::fila, id).stream().findFirst()
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el análisis " + id));
    }

    /** La evidencia debe existir en el reporte y valer lo mismo (los números se comparan por valor). */
    static void verificar(Evidencia evidencia, JsonNode reporte) {
        JsonNode dato = reporte.at(evidencia.campo());
        if (dato.isMissingNode() || !dato.isValueNode()) {
            throw new ReglaDeNegocioException("La evidencia " + evidencia.campo() + " no existe en el reporte");
        }
        boolean coincide;
        if (dato.isNumber()) {
            try {
                coincide = dato.decimalValue().compareTo(new BigDecimal(evidencia.valor().trim())) == 0;
            } catch (NumberFormatException e) {
                coincide = false;
            }
        } else {
            coincide = dato.asString().equals(evidencia.valor().trim());
        }
        if (!coincide) {
            throw new ReglaDeNegocioException("La evidencia " + evidencia.campo() + " dice " + evidencia.valor()
                    + ", pero el reporte dice " + (dato.isNull() ? "null" : dato.asString()));
        }
    }

    /** Cada número con decimales del resumen debe ser algún valor del reporte. */
    static void verificarCifrasDelResumen(String resumen, JsonNode reporte) {
        Set<BigDecimal> valores = new HashSet<>();
        reunirNumeros(reporte, valores);
        Matcher numeros = DECIMAL.matcher(resumen);
        while (numeros.find()) {
            BigDecimal cifra = new BigDecimal(numeros.group().replace(",", "")).stripTrailingZeros();
            if (!valores.contains(cifra)) {
                throw new ReglaDeNegocioException("El resumen menciona " + numeros.group()
                        + ", que no es ningún dato del reporte");
            }
        }
    }

    private static void reunirNumeros(JsonNode nodo, Set<BigDecimal> valores) {
        if (nodo.isNumber()) {
            valores.add(nodo.decimalValue().stripTrailingZeros());
            // Un porcentaje o un monto negativo puede citarse sin el signo.
            valores.add(nodo.decimalValue().abs().stripTrailingZeros());
        } else if (nodo.isContainer()) {
            nodo.values().forEach(hijo -> reunirNumeros(hijo, valores));
        }
    }

    private AnalisisResponse fila(ResultSet rs, int numero) throws SQLException {
        Short estacion = rs.getObject("estacion_id") == null ? null : rs.getShort("estacion_id");
        return new AnalisisResponse(rs.getLong("id"), rs.getString("tipo_periodo"), rs.getString("periodo"), estacion,
                rs.getString("resumen"), json.readValue(rs.getString("hallazgos"), HALLAZGOS), rs.getString("modelo"),
                Fechas.enPeru(rs.getObject("creado_en", java.time.OffsetDateTime.class)));
    }
}
