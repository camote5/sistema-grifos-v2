package pe.edu.tecsup.grifo.central.puerta;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import pe.edu.tecsup.grifo.central.comun.CircuitoAbiertoException;
import pe.edu.tecsup.grifo.central.comun.Fechas;
import pe.edu.tecsup.grifo.central.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.central.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.central.sede.Sede;
import pe.edu.tecsup.grifo.central.sede.SedeRepository;
import pe.edu.tecsup.grifo.central.sede.ServicioDeSedes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * La puerta del dueño (docs/v2/backend.md 4.23): las mismas rutas que la app ya usa contra una sede, respondidas por
 * el centro para TODAS las sedes. En el centro «la estación» es la sede, y su id es el de la sede.
 * <ul>
 * <li>Lo que es en vivo (monitoreo, precios vigentes) se le pide a cada sede con el token del dueño y se reúne.</li>
 * <li>Si una sede no responde, se muestra lo último que sincronizó (modelo consolidado) con su aviso.</li>
 * <li>Las series de ventas salen del consolidado.</li>
 * </ul>
 * Las respuestas de las sedes se tratan como árboles JSON: un campo que el centro no conoce pasa tal cual a la app.
 */
@Service
public class PuertaDelDueno {

    private static final Logger log = LoggerFactory.getLogger(PuertaDelDueno.class);
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final List<String> ORDEN_DE_UNIDADES = List.of("GAL", "L", "M3", "UND");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm");
    static final int DIAS_DE_SERIE = 92;
    /** Lo más que se espera a todas las sedes juntas: la app corta a los 15 s. */
    static final Duration ESPERA_TOTAL = Duration.ofSeconds(6);

    private final SedeRepository sedes;
    private final ServicioDeSedes servicio;
    private final ClienteDeCeldas celdas;
    private final JdbcTemplate jdbc;

    public PuertaDelDueno(SedeRepository sedes, ServicioDeSedes servicio, ClienteDeCeldas celdas, JdbcTemplate jdbc) {
        this.sedes = sedes;
        this.servicio = servicio;
        this.celdas = celdas;
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- monitoreo

    public ObjectNode resumen(String autorizacion) {
        List<ObjectNode> detalle = new ArrayList<>();
        long islas = 0;
        long islasActivas = 0;
        long alertas = 0;
        boolean algunaSinDatosEnVivo = false;
        List<Sede> lasSedes = activas();
        Map<String, Consulta> consultas = enParalelo(lasSedes, sede -> pedirResumen(sede, autorizacion));
        for (Sede sede : lasSedes) {
            Consulta consulta = consultas.get(sede.getCodigo());
            JsonNode deLaSede = consulta.datos();
            ObjectNode estacion = deLaSede == null ? null : estacionDe(deLaSede, sede);
            if (estacion == null) {
                estacion = respaldo(sede, consulta.rechazo());
                alertas++;
                algunaSinDatosEnVivo = true;
            } else {
                islas += deLaSede.path("islas").asLong(0);
                islasActivas += deLaSede.path("islasActivas").asLong(0);
                alertas += deLaSede.path("alertas").asLong(0);
            }
            detalle.add(estacion);
        }
        ObjectNode resumen = JSON.objectNode();
        resumen.put("fecha", LocalDate.now(Fechas.ZONA).toString());
        resumen.put("estaciones", detalle.size());
        resumen.put("estacionesBloqueadas", detalle.stream().filter(e -> e.path("bloqueada").asBoolean(false)).count());
        resumen.put("islasActivas", islasActivas);
        resumen.put("islas", islas);
        long ventas = 0;
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal galones = BigDecimal.ZERO;
        BigDecimal ayer = null;
        Map<String, BigDecimal> porMedio = new LinkedHashMap<>();
        Map<String, BigDecimal> porUnidad = new LinkedHashMap<>();
        for (ObjectNode estacion : detalle) {
            JsonNode hoy = estacion.path("hoy");
            ventas += hoy.path("ventas").asLong(0);
            total = total.add(decimal(hoy.get("total")));
            galones = galones.add(decimal(hoy.get("galones")));
            if (hoy.hasNonNull("ayerMismaHora")) {
                ayer = (ayer == null ? BigDecimal.ZERO : ayer).add(decimal(hoy.get("ayerMismaHora")));
            }
            if (hoy.path("porMedioDePago").isObject()) {
                hoy.get("porMedioDePago").properties()
                        .forEach(p -> porMedio.merge(p.getKey(), decimal(p.getValue()), BigDecimal::add));
            }
            for (JsonNode volumen : hoy.path("volumenes")) {
                porUnidad.merge(volumen.path("unidad").asString(""), decimal(volumen.get("cantidad")), BigDecimal::add);
            }
        }
        resumen.put("ventas", ventas);
        resumen.put("total", total);
        resumen.put("galones", galones);
        ObjectNode medios = resumen.putObject("porMedioDePago");
        porMedio.forEach(medios::put);
        if (algunaSinDatosEnVivo) {
            // De una sede sin datos en vivo no se sabe cuánto vendió ayer: comparar el total de hoy (que sí la incluye)
            // con un «ayer» incompleto daría una variación falsa. Mejor no darla.
            ayer = null;
        }
        if (ayer == null) {
            resumen.putNull("ayerMismaHora");
        } else {
            resumen.put("ayerMismaHora", ayer);
        }
        BigDecimal variacion = variacion(total, ayer);
        if (variacion == null) {
            resumen.putNull("variacion");
        } else {
            resumen.put("variacion", variacion);
        }
        resumen.put("alertas", alertas);
        ArrayNode lista = resumen.putArray("detalle");
        detalle.forEach(lista::add);
        resumen.put("actualizadoEn", iso(Fechas.ahora()));
        resumen.set("volumenes", volumenes(porUnidad));
        return resumen;
    }

    public ObjectNode estacion(int sedeId, String autorizacion) {
        Sede sede = sede(sedeId);
        Consulta consulta = pedirResumen(sede, autorizacion);
        ObjectNode estacion = consulta.datos() == null ? null : estacionDe(consulta.datos(), sede);
        return estacion == null ? respaldo(sede, consulta.rechazo()) : estacion;
    }

    /**
     * El bloqueo queda como orden en el centro (la sede la recoge en su latido, aunque ahora no esté a la mano) y
     * además se intenta en el acto en la sede, para no esperar esos 30 s cuando sí responde.
     */
    public ObjectNode bloqueo(int sedeId, boolean bloquear, String motivo, String quien, String autorizacion) {
        Sede sede = sede(sedeId);
        var estado = servicio.cambiarBloqueo(sede.getCodigo(), bloquear, motivo, quien);
        try {
            JsonNode deLaSede = pedirResumen(sede, autorizacion).datos();
            Long estacionDeLaSede = deLaSede == null ? null : idDeLaEstacion(deLaSede, sede);
            if (estacionDeLaSede != null) {
                ObjectNode cuerpo = JSON.objectNode().put("bloquear", bloquear);
                if (bloquear) {
                    cuerpo.put("motivo", estado.bloqueoMotivo());
                }
                celdas.post(sede, "/api/v1/estaciones/" + estacionDeLaSede + "/bloqueo", autorizacion, cuerpo);
            }
        } catch (RuntimeException e) {
            if (seAvisa(e)) {
                log.warn("La sede {} no aplicó el bloqueo en el acto (lo hará en su siguiente latido): {}", sede.getCodigo(),
                        e.getMessage());
            }
        }
        ObjectNode respuesta = JSON.objectNode().put("id", sedeId).put("nombre", sede.getNombre())
                .put("bloqueada", estado.bloqueada());
        if (estado.bloqueoMotivo() == null) {
            respuesta.putNull("bloqueoMotivo");
        } else {
            respuesta.put("bloqueoMotivo", estado.bloqueoMotivo());
        }
        return respuesta;
    }

    /**
     * Una falla real de la sede se avisa en el log siempre. Con su cortacircuito abierto (docs/v2/backend.md 4.25) la
     * llamada ni se intentó y eso ya quedó dicho una vez al abrirse: no se repite una línea por cada consulta del dueño.
     */
    private static boolean seAvisa(RuntimeException e) {
        return !(e instanceof CircuitoAbiertoException);
    }

    /** Lo que respondió una sede; sin datos, y con {@code rechazo} si respondió pero no aceptó la consulta. */
    private record Consulta(JsonNode datos, String rechazo) {
    }

    private Consulta pedirResumen(Sede sede, String autorizacion) {
        try {
            return new Consulta(celdas.get(sede, "/api/v1/monitoreo/resumen", autorizacion), null);
        } catch (HttpClientErrorException e) {
            // No es un corte: la sede respondió y dijo que no (p. ej. no confía en la llave del centro).
            log.warn("La sede {} no aceptó la consulta del dueño: {}", sede.getCodigo(), e.getStatusCode());
            return new Consulta(null, String.valueOf(e.getStatusCode().value()));
        } catch (RuntimeException e) {
            if (seAvisa(e)) {
                log.warn("La sede {} no respondió al monitoreo: {}", sede.getCodigo(), e.getMessage());
            }
            return new Consulta(null, null);
        }
    }

    /**
     * Pregunta a todas las sedes a la vez (un hilo virtual por sede) y espera como mucho {@link #ESPERA_TOTAL}: una
     * sede colgada no hace esperar a las demás ni agota el tiempo de la app. La que no llegó cuenta como sin respuesta.
     */
    private Map<String, Consulta> enParalelo(List<Sede> lasSedes, Function<Sede, Consulta> pregunta) {
        Map<String, Consulta> respuestas = new HashMap<>();
        try (ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor()) {
            Map<String, Future<Consulta>> tareas = new LinkedHashMap<>();
            lasSedes.forEach(sede -> tareas.put(sede.getCodigo(), hilos.submit(() -> pregunta.apply(sede))));
            long limite = System.nanoTime() + ESPERA_TOTAL.toNanos();
            for (var tarea : tareas.entrySet()) {
                try {
                    respuestas.put(tarea.getKey(), tarea.getValue()
                            .get(Math.max(1, limite - System.nanoTime()), TimeUnit.NANOSECONDS));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    respuestas.put(tarea.getKey(), new Consulta(null, null));
                } catch (ExecutionException | TimeoutException e) {
                    tarea.getValue().cancel(true);
                    respuestas.put(tarea.getKey(), new Consulta(null, null));
                }
            }
        }
        return respuestas;
    }

    /** La estación de la sede dentro de su resumen (una celda tiene una sola), ya con el id de la sede. */
    private static ObjectNode estacionDe(JsonNode resumenDeLaSede, Sede sede) {
        JsonNode elegida = estacionCruda(resumenDeLaSede, sede);
        if (elegida == null) {
            return null;
        }
        // La app lee «hoy» y «comprobantes» sin comprobar: una estación sin ellos (una sede de otra versión) no pasa.
        if (!elegida.path("hoy").isObject() || !elegida.path("comprobantes").isObject()) {
            return null;
        }
        ObjectNode estacion = ((ObjectNode) elegida).deepCopy();
        estacion.put("estacionId", sede.getId());
        return estacion;
    }

    private static Long idDeLaEstacion(JsonNode resumenDeLaSede, Sede sede) {
        JsonNode elegida = estacionCruda(resumenDeLaSede, sede);
        return elegida == null || !elegida.hasNonNull("estacionId") ? null : elegida.get("estacionId").asLong();
    }

    private static JsonNode estacionCruda(JsonNode resumenDeLaSede, Sede sede) {
        JsonNode detalle = resumenDeLaSede.path("detalle");
        if (!detalle.isArray() || detalle.isEmpty()) {
            return null;
        }
        for (JsonNode estacion : detalle) {
            if (estacion.isObject() && sede.getCodigo().equalsIgnoreCase(estacion.path("codigo").asString(""))) {
                return estacion;
            }
        }
        return detalle.get(0).isObject() ? detalle.get(0) : null;
    }

    /** Una sede que no responde: lo de hoy según lo último que sincronizó, sus tanques y el aviso de que no es en vivo. */
    private ObjectNode respaldo(Sede sede, String rechazo) {
        short id = sede.getId();
        OffsetDateTime inicio = Fechas.inicioDelDia(LocalDate.now(Fechas.ZONA));
        ObjectNode estacion = JSON.objectNode();
        estacion.put("estacionId", id).put("codigo", sede.getCodigo()).put("nombre", sede.getNombre())
                .put("bloqueada", sede.isBloqueada());
        if (sede.getBloqueoMotivo() == null) {
            estacion.putNull("bloqueoMotivo");
        } else {
            estacion.put("bloqueoMotivo", sede.getBloqueoMotivo());
        }
        ObjectNode hoy = estacion.putObject("hoy");
        Map<String, Object> ventas = jdbc.queryForMap("SELECT count(*) AS ventas, COALESCE(sum(total), 0) AS total,"
                + " max(fecha_hora) AS ultima FROM consolidado.venta WHERE sede_id = ? AND estado = 'EMITIDA'"
                + " AND fecha_hora >= ?", id, inicio);
        hoy.put("ventas", ((Number) ventas.get("ventas")).longValue());
        hoy.put("total", (BigDecimal) ventas.get("total"));
        Map<String, BigDecimal> porUnidad = new LinkedHashMap<>();
        jdbc.query("SELECT COALESCE(p.unidad, 'GAL') AS unidad, sum(d.cantidad) AS cantidad FROM consolidado.venta_detalle d"
                + " JOIN consolidado.venta v ON v.sede_id = d.sede_id AND v.id = d.venta_id"
                + " LEFT JOIN consolidado.producto p ON p.sede_id = d.sede_id AND p.id = d.producto_id"
                + " WHERE v.sede_id = ? AND v.estado = 'EMITIDA' AND v.fecha_hora >= ? GROUP BY 1",
                rs -> { porUnidad.put(rs.getString("unidad"), rs.getBigDecimal("cantidad")); }, id, inicio);
        hoy.put("galones", porUnidad.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add));
        ObjectNode medios = hoy.putObject("porMedioDePago");
        jdbc.query("SELECT p.medio_pago, sum(p.monto) AS monto FROM consolidado.pago_venta p"
                + " JOIN consolidado.venta v ON v.sede_id = p.sede_id AND v.id = p.venta_id"
                + " WHERE v.sede_id = ? AND v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND p.medio_pago IS NOT NULL GROUP BY 1",
                rs -> { medios.put(rs.getString("medio_pago"), rs.getBigDecimal("monto")); }, id, inicio);
        hoy.putNull("ayerMismaHora");
        hoy.putNull("variacion");
        Object ultima = ventas.get("ultima");
        if (ultima == null) {
            hoy.putNull("ultimaVenta");
        } else {
            hoy.put("ultimaVenta", jdbc.queryForObject("SELECT max(fecha_hora) FROM consolidado.venta WHERE sede_id = ?"
                    + " AND estado = 'EMITIDA' AND fecha_hora >= ?", OffsetDateTime.class, id, inicio)
                    .atZoneSameInstant(Fechas.ZONA).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        }
        hoy.set("volumenes", volumenes(porUnidad));
        estacion.putArray("islas");
        estacion.putArray("cajasAbiertas");
        estacion.put("cajasPorCerrar", 0);
        ArrayNode tanques = estacion.putArray("tanques");
        jdbc.query("SELECT t.id, t.codigo, COALESCE(p.nombre, '') AS producto, p.unidad, t.stock_gal, t.capacidad_gal,"
                + " t.porcentaje, t.nivel FROM consolidado.tanque t LEFT JOIN consolidado.producto p"
                + " ON p.sede_id = t.sede_id AND p.id = t.producto_id WHERE t.sede_id = ? AND COALESCE(t.activo, true)"
                + " ORDER BY t.codigo", rs -> {
                    ObjectNode tanque = tanques.addObject();
                    tanque.put("tanqueId", rs.getLong("id")).put("tanque", rs.getString("codigo"))
                            .put("producto", rs.getString("producto"))
                            .put("stockGal", cero(rs.getBigDecimal("stock_gal")))
                            .put("capacidadGal", cero(rs.getBigDecimal("capacidad_gal")))
                            .put("porcentaje", cero(rs.getBigDecimal("porcentaje")))
                            .put("nivel", rs.getString("nivel") == null ? "NORMAL" : rs.getString("nivel"))
                            .put("unidad", rs.getString("unidad"));
                }, id);
        estacion.putArray("ultimasVentas");
        estacion.putObject("comprobantes").put("enCola", 0).put("rechazadosHoy", 0);
        OffsetDateTime latido = sede.getUltimoLatido();
        estacion.putArray("alertas").add((rechazo != null
                ? "La sede no aceptó la consulta (" + rechazo + ")"
                : "Sin conexión con la sede" + (latido == null ? ""
                        : " desde las " + latido.atZoneSameInstant(Fechas.ZONA).format(HORA)))
                + ": se muestra lo último que sincronizó");
        estacion.put("actualizadoEn", iso(sede.getUltimoLoteEn() == null ? Fechas.ahora() : sede.getUltimoLoteEn()));
        return estacion;
    }

    // ---------------------------------------------------------------- series de ventas (consolidado)

    private static final String FILTRO_DE_SERIE = " FROM consolidado.venta v JOIN sede s ON s.id = v.sede_id"
            + " WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND v.fecha_hora < ? AND (?::smallint IS NULL OR v.sede_id = ?)";
    private static final String DIA = "(v.fecha_hora AT TIME ZONE 'America/Lima')::date";

    /** Una fila por día con ventas, sumando las sedes (o la elegida). */
    public ArrayNode serieDeDias(String desde, String hasta, Integer sedeId) {
        Object[] filtro = filtroDeSerie(desde, hasta, sedeId);
        Map<String, ObjectNode> dias = new LinkedHashMap<>();
        jdbc.query("SELECT " + DIA + " AS dia, count(*) AS ventas, sum(v.total) AS total" + FILTRO_DE_SERIE
                + " GROUP BY 1 ORDER BY 1", rs -> {
                    dias.put(rs.getString("dia"), JSON.objectNode().put("fecha", rs.getString("dia"))
                            .put("ventas", rs.getLong("ventas")).put("total", rs.getBigDecimal("total")));
                }, filtro);
        Map<String, Map<String, BigDecimal>> volumenes = new LinkedHashMap<>();
        jdbc.query("SELECT " + DIA + " AS dia, COALESCE(p.unidad, 'GAL') AS unidad, sum(d.cantidad) AS cantidad"
                + " FROM consolidado.venta_detalle d JOIN consolidado.venta v ON v.sede_id = d.sede_id AND v.id = d.venta_id"
                + " JOIN sede s ON s.id = v.sede_id LEFT JOIN consolidado.producto p ON p.sede_id = d.sede_id AND p.id = d.producto_id"
                + " WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND v.fecha_hora < ? AND (?::smallint IS NULL OR v.sede_id = ?)"
                + " GROUP BY 1, 2", rs -> {
                    volumenes.computeIfAbsent(rs.getString("dia"), d -> new LinkedHashMap<>())
                            .put(rs.getString("unidad"), rs.getBigDecimal("cantidad"));
                }, filtro);
        ArrayNode serie = JSON.arrayNode();
        dias.forEach((dia, fila) -> {
            fila.set("volumenes", volumenes(volumenes.getOrDefault(dia, Map.of())));
            serie.add(fila);
        });
        return serie;
    }

    /** Una fila por día y sede con ventas. */
    public ArrayNode serie(String desde, String hasta, Integer sedeId) {
        Object[] filtro = filtroDeSerie(desde, hasta, sedeId);
        Map<String, ObjectNode> filas = new LinkedHashMap<>();
        jdbc.query("SELECT " + DIA + " AS dia, v.sede_id, s.codigo, count(*) AS ventas, sum(v.total) AS total"
                + FILTRO_DE_SERIE + " GROUP BY 1, 2, 3 ORDER BY 1, 3", rs -> {
                    filas.put(rs.getString("dia") + "|" + rs.getInt("sede_id"), JSON.objectNode()
                            .put("fecha", rs.getString("dia")).put("estacionId", rs.getInt("sede_id"))
                            .put("estacionCodigo", rs.getString("codigo")).put("ventas", rs.getLong("ventas"))
                            .put("total", rs.getBigDecimal("total")));
                }, filtro);
        Map<String, Map<String, BigDecimal>> volumenes = new LinkedHashMap<>();
        jdbc.query("SELECT " + DIA + " AS dia, v.sede_id, COALESCE(p.unidad, 'GAL') AS unidad, sum(d.cantidad) AS cantidad"
                + " FROM consolidado.venta_detalle d JOIN consolidado.venta v ON v.sede_id = d.sede_id AND v.id = d.venta_id"
                + " JOIN sede s ON s.id = v.sede_id LEFT JOIN consolidado.producto p ON p.sede_id = d.sede_id AND p.id = d.producto_id"
                + " WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND v.fecha_hora < ? AND (?::smallint IS NULL OR v.sede_id = ?)"
                + " GROUP BY 1, 2, 3", rs -> {
                    volumenes.computeIfAbsent(rs.getString("dia") + "|" + rs.getInt("sede_id"), d -> new LinkedHashMap<>())
                            .put(rs.getString("unidad"), rs.getBigDecimal("cantidad"));
                }, filtro);
        ArrayNode serie = JSON.arrayNode();
        filas.forEach((clave, fila) -> {
            fila.set("volumenes", volumenes(volumenes.getOrDefault(clave, Map.of())));
            serie.add(fila);
        });
        return serie;
    }

    private Object[] filtroDeSerie(String desde, String hasta, Integer sedeId) {
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        LocalDate fin = fecha(hasta, hoy);
        LocalDate inicio = fecha(desde, fin.minusDays(29));
        if (inicio.getYear() < 2000 || fin.getYear() > 2100) {
            throw new ReglaDeNegocioException("Las fechas deben estar entre 2000 y 2100");
        }
        if (inicio.isAfter(fin)) {
            throw new ReglaDeNegocioException("La fecha «desde» no puede ser posterior a «hasta»");
        }
        if (ChronoUnit.DAYS.between(inicio, fin) >= DIAS_DE_SERIE) {
            throw new ReglaDeNegocioException("La serie admite hasta " + DIAS_DE_SERIE + " días");
        }
        Short sede = sedeId == null ? null : sede(sedeId).getId();
        return new Object[] {Fechas.inicioDelDia(inicio), Fechas.inicioDelDia(fin.plusDays(1)), sede, sede};
    }

    private static LocalDate fecha(String texto, LocalDate porDefecto) {
        if (texto == null || texto.isBlank()) {
            return porDefecto;
        }
        try {
            return LocalDate.parse(texto.strip());
        } catch (DateTimeParseException e) {
            throw new ReglaDeNegocioException("La fecha debe tener la forma AAAA-MM-DD");
        }
    }

    // ---------------------------------------------------------------- combustibles y precios

    /** Los combustibles del catálogo que alguna sede vende. Su id aquí es el número de su código (001 → 1). */
    public ArrayNode combustibles() {
        ArrayNode lista = JSON.arrayNode();
        // Una fila por combustible aunque dos sedes escriban su código distinto («002» y «2»): manda el número. De las
        // filas de un mismo combustible se prefiere la que trae nombre.
        jdbc.query("SELECT DISTINCT ON (codigo::int) codigo::int AS numero, COALESCE(nombre, lpad(codigo, 3, '0')) AS nombre,"
                + " unidad, combustible_clave FROM consolidado.producto WHERE combustible_clave IS NOT NULL AND codigo ~ '^[0-9]{1,6}$'"
                + " ORDER BY codigo::int, (nombre IS NULL), sede_id", rs -> {
                    ObjectNode producto = lista.addObject();
                    producto.put("id", rs.getInt("numero")).put("codigo", String.format("%03d", rs.getInt("numero")))
                            .put("nombre", rs.getString("nombre")).putNull("precioVigente");
                    producto.put("unidad", rs.getString("unidad"));
                    // La clave del catálogo: con ella la app pide a ms-precios el precio de emergencia de ese combustible.
                    producto.put("clave", rs.getString("combustible_clave"));
                });
        return lista;
    }

    /** El precio de ese combustible en cada sede, pedido a todas a la vez; la que no responde no aparece. */
    public ArrayNode preciosPorSede(int combustible, String autorizacion) {
        List<Sede> lasSedes = activas();
        Map<String, Consulta> respuestas = enParalelo(lasSedes, sede -> precioEn(sede, combustible, autorizacion));
        ArrayNode precios = JSON.arrayNode();
        for (Sede sede : lasSedes) {
            JsonNode precio = respuestas.get(sede.getCodigo()).datos();
            if (precio != null) {
                precios.add(precio);
            }
        }
        return precios;
    }

    private Consulta precioEn(Sede sede, int combustible, String autorizacion) {
        try {
            for (JsonNode producto : celdas.get(sede, "/api/v1/productos?tipo=COMBUSTIBLE&soloActivos=false", autorizacion)) {
                String codigo = producto.path("codigo").asString("");
                if (!codigo.matches("[0-9]{1,6}") || Integer.parseInt(codigo) != combustible) {
                    continue;
                }
                for (JsonNode precio : celdas.get(sede, "/api/v1/productos/" + producto.path("id").asLong()
                        + "/precios-por-estacion", autorizacion)) {
                    if (precio.isObject()) {   // una celda tiene una sola estación
                        ObjectNode fila = ((ObjectNode) precio).deepCopy();
                        fila.put("estacionId", sede.getId());
                        return new Consulta(fila, null);
                    }
                }
            }
        } catch (RuntimeException e) {
            if (seAvisa(e)) {
                log.warn("La sede {} no respondió con sus precios: {}", sede.getCodigo(), e.getMessage());
            }
        }
        return new Consulta(null, null);
    }

    // ---------------------------------------------------------------- utilidades

    private List<Sede> activas() {
        return sedes.findAllByOrderByCodigo().stream().filter(Sede::isActiva).toList();
    }

    private Sede sede(int id) {
        if (id < 1 || id > Short.MAX_VALUE) {
            throw new RecursoNoEncontradoException("No existe la sede " + id);
        }
        return sedes.findById((short) id).orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + id));
    }

    /** Con segundos siempre, como las fechas de una sede (OffsetDateTime.toString() los omite si son :00). */
    private static String iso(OffsetDateTime fecha) {
        return fecha.atZoneSameInstant(Fechas.ZONA).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
    }

    private static BigDecimal decimal(JsonNode nodo) {
        return nodo == null || !nodo.isNumber() ? BigDecimal.ZERO : nodo.decimalValue();
    }

    private static BigDecimal cero(BigDecimal valor) {
        return valor == null ? BigDecimal.ZERO : valor;
    }

    private static BigDecimal variacion(BigDecimal actual, BigDecimal anterior) {
        if (anterior == null || anterior.signum() == 0) {
            return null;
        }
        return actual.subtract(anterior).multiply(BigDecimal.valueOf(100)).divide(anterior, 1, RoundingMode.HALF_UP);
    }

    /** Por unidad, en el orden gal, L, m³: galones y metros cúbicos no se suman. */
    private static ArrayNode volumenes(Map<String, BigDecimal> porUnidad) {
        ArrayNode lista = JSON.arrayNode();
        porUnidad.entrySet().stream()
                .sorted((a, b) -> Integer.compare(orden(a.getKey()), orden(b.getKey())))
                .forEach(v -> lista.addObject().put("unidad", v.getKey()).put("cantidad", v.getValue()));
        return lista;
    }

    private static int orden(String unidad) {
        int posicion = ORDEN_DE_UNIDADES.indexOf(unidad);
        return posicion < 0 ? ORDEN_DE_UNIDADES.size() : posicion;
    }
}
