package pe.edu.tecsup.grifo.central.consolidado;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.central.comun.DatoInvalidoException;
import pe.edu.tecsup.grifo.central.comun.Fechas;
import pe.edu.tecsup.grifo.central.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.central.consolidado.Lote.Fila;
import pe.edu.tecsup.grifo.central.consolidado.Lote.Recibido;
import pe.edu.tecsup.grifo.central.consolidado.Lote.Sincronizacion;
import pe.edu.tecsup.grifo.central.novedad.NovedadesDelCentro;
import pe.edu.tecsup.grifo.central.sede.Sede;
import pe.edu.tecsup.grifo.central.sede.SedeRepository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Guarda en el esquema «consolidado» lo que envía cada celda. La sede de cada fila es SIEMPRE la de la clave con que
 * la celda se identificó: lo que digan los datos no cuenta. PostgreSQL convierte cada fila con jsonb_populate_record,
 * que ignora las columnas que no conoce y deja en NULL las que falten: así conviven celdas de versiones distintas.
 */
@Service
public class Consolidado {

    /** La versión del contrato de eventos que este servicio habla. */
    public static final int VERSION = 1;

    /** Las tablas con id propio. Los nombres van a SQL: solo se aceptan los de esta lista. */
    static final List<String> TABLAS = List.of("estacion", "usuario", "operador", "terminal", "turno", "turno_caja",
            "venta", "producto", "despacho", "manguera", "surtidor", "isla", "serie_comprobante", "comprobante", "tanque");
    /** Los hijos de una venta: llegan dentro de ella y se reemplazan con ella. */
    static final Map<String, String> HIJOS_DE_VENTA = Map.of("detalles", "venta_detalle", "pagos", "pago_venta");

    public static final String ANOTAR_LOTE = "UPDATE sede SET ultimo_lote = ?, ultimo_lote_en = now(),"
            + " filas_recibidas = filas_recibidas + ? WHERE id = ?";

    private final JdbcTemplate jdbc;
    private final SedeRepository sedes;
    private final NovedadesDelCentro novedades;
    private final Map<String, String> sentencias = new ConcurrentHashMap<>();

    public Consolidado(JdbcTemplate jdbc, SedeRepository sedes, NovedadesDelCentro novedades) {
        this.jdbc = jdbc;
        this.sedes = sedes;
        this.novedades = novedades;
    }

    /** O entra todo el lote o no entra nada. */
    @Transactional
    public Recibido recibir(String codigoDeSede, Lote lote) {
        Sede sede = buscar(codigoDeSede);
        int recibidas = 0;
        int ignoradas = 0;
        for (Fila fila : lote.filas()) {
            if (fila == null || fila.tabla() == null || fila.id() == null) {
                throw new DatoInvalidoException("Cada fila lleva su tabla y su id");
            }
            String tabla = fila.tabla().toLowerCase(Locale.ROOT);
            if ("novedad".equals(tabla)) {
                // no es una copia: se anota una vez y no se reemplaza ni se borra (4.29). La incompleta se ignora.
                try {
                    if (!Boolean.TRUE.equals(fila.borrada()) && fila.datos() instanceof ObjectNode datos
                            && novedades.anotar(sede.getId(), fila.id(), datos)) {
                        recibidas++;
                    } else {
                        ignoradas++;
                    }
                } catch (DataIntegrityViolationException e) {
                    // como las demás filas: 400, y la celda la envía de a una
                    throw new DatoInvalidoException("La fila novedad " + fila.id() + " tiene un dato que no se puede guardar");
                }
                continue;
            }
            if (!TABLAS.contains(tabla)) {
                ignoradas++;   // de una celda más nueva: se guardará cuando el centro se actualice
                continue;
            }
            try {
                if (Boolean.TRUE.equals(fila.borrada())) {
                    borrar(tabla, sede.getId(), fila.id());
                } else {
                    if (fila.datos() == null || !fila.datos().isObject()) {
                        throw new DatoInvalidoException("La fila " + tabla + " " + fila.id() + " no trae sus datos");
                    }
                    guardar(tabla, sede.getId(), fila.id(), (ObjectNode) fila.datos());
                }
            } catch (DataIntegrityViolationException e) {
                // un dato que no cabe o no convierte: es culpa de la fila (400). Lo demás (base caída, interbloqueo)
                // sale como error del servidor y la celda reintenta el lote tal cual.
                throw new DatoInvalidoException("La fila " + tabla + " " + fila.id() + " tiene un dato que no se puede guardar");
            }
            recibidas++;
        }
        // Solo sus tres columnas y por SQL: guardar la entidad entera reescribiría la fila con lo leído al empezar el
        // lote y pisaría un bloqueo, una clave nueva o un latido que hubieran entrado mientras tanto.
        jdbc.update(ANOTAR_LOTE, lote.lote(), recibidas, sede.getId());
        return new Recibido(VERSION, recibidas, ignoradas);
    }

    @Transactional(readOnly = true)
    public Sincronizacion estado(String codigoDeSede) {
        Sede sede = buscar(codigoDeSede);
        Map<String, Long> filas = new LinkedHashMap<>();
        for (String tabla : TABLAS) {
            filas.put(tabla, contar(tabla, sede.getId()));
            if ("venta".equals(tabla)) {
                filas.put("venta_detalle", contar("venta_detalle", sede.getId()));
                filas.put("pago_venta", contar("pago_venta", sede.getId()));
            }
        }
        return new Sincronizacion(sede.getUltimoLote(), Fechas.enLima(sede.getUltimoLoteEn()), sede.getFilasRecibidas(),
                sede.getPendientesDeEnvio(), filas);
    }

    private long contar(String tabla, short sedeId) {
        return jdbc.queryForObject("SELECT count(*) FROM consolidado." + tabla + " WHERE sede_id = ?", Long.class, sedeId);
    }

    private void guardar(String tabla, short sedeId, long id, ObjectNode datos) {
        ObjectNode fila = datos.deepCopy();
        fila.put("sede_id", sedeId);
        fila.put("id", id);
        if ("venta".equals(tabla)) {
            for (var hijo : HIJOS_DE_VENTA.entrySet()) {
                reemplazarHijos(hijo.getValue(), sedeId, id, fila.remove(hijo.getKey()));
            }
            JsonNode despachos = fila.remove("despachos");
            if (despachos != null && despachos.isArray()) {
                for (JsonNode despacho : despachos) {
                    if (despacho.isObject() && despacho.hasNonNull("id")) {
                        guardar("despacho", sedeId, despacho.get("id").asLong(), (ObjectNode) despacho);
                    }
                }
            }
        }
        jdbc.update(sentencias.computeIfAbsent(tabla, this::sentencia), fila.toString());
    }

    private void reemplazarHijos(String tabla, short sedeId, long ventaId, JsonNode hijos) {
        jdbc.update("DELETE FROM consolidado." + tabla + " WHERE sede_id = ? AND venta_id = ?", sedeId, ventaId);
        if (hijos == null || !hijos.isArray() || hijos.isEmpty()) {
            return;
        }
        ArrayNode filas = JsonNodeFactory.instance.arrayNode();
        for (JsonNode hijo : hijos) {
            if (hijo.isObject()) {
                ObjectNode fila = ((ObjectNode) hijo).deepCopy();
                fila.put("sede_id", sedeId);
                fila.put("venta_id", ventaId);
                filas.add(fila);
            }
        }
        jdbc.update(sentencias.computeIfAbsent("hijos:" + tabla, clave -> {
            String columnas = String.join(", ", columnas(tabla));
            return "INSERT INTO consolidado." + tabla + " (" + columnas + ") SELECT " + columnas
                    + " FROM jsonb_populate_recordset(NULL::consolidado." + tabla + ", ?::jsonb)";
        }), filas.toString());
    }

    private void borrar(String tabla, short sedeId, long id) {
        jdbc.update("DELETE FROM consolidado." + tabla + " WHERE sede_id = ? AND id = ?", sedeId, id);
        if ("venta".equals(tabla)) {
            for (String hijo : HIJOS_DE_VENTA.values()) {
                jdbc.update("DELETE FROM consolidado." + hijo + " WHERE sede_id = ? AND venta_id = ?", sedeId, id);
            }
        }
    }

    /** INSERT … ON CONFLICT que pone o reemplaza la fila entera. Se arma una vez por tabla con sus columnas reales. */
    private String sentencia(String tabla) {
        List<String> columnas = columnas(tabla);
        String lista = String.join(", ", columnas);
        // jsonb_populate_record deja en NULL la clave que falta, no en el DEFAULT: una sede anterior a V35 no envía esta.
        String valores = columnas.stream().map(c -> c.equals("confirmo_parecida") ? "COALESCE(" + c + ", false)" : c)
                .collect(Collectors.joining(", "));
        String cambios = columnas.stream().filter(c -> !c.equals("sede_id") && !c.equals("id"))
                .map(c -> c + " = EXCLUDED." + c).collect(Collectors.joining(", "));
        return "INSERT INTO consolidado." + tabla + " (" + lista + ") SELECT " + valores
                + " FROM jsonb_populate_record(NULL::consolidado." + tabla + ", ?::jsonb)"
                + " ON CONFLICT (sede_id, id) DO UPDATE SET " + cambios + ", recibido_en = now()";
    }

    private List<String> columnas(String tabla) {
        return jdbc.queryForList("SELECT column_name::text FROM information_schema.columns WHERE table_schema = 'consolidado'"
                + " AND table_name = ? AND column_name <> 'recibido_en' ORDER BY ordinal_position", String.class, tabla);
    }

    private Sede buscar(String codigo) {
        String limpio = codigo == null ? "" : codigo.strip().toUpperCase(Locale.ROOT);
        return sedes.findByCodigo(limpio).orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + limpio));
    }
}
