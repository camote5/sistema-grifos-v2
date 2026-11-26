package pe.edu.tecsup.grifo.reporte;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.Volumen;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.inventario.MermaService;
import pe.edu.tecsup.grifo.inventario.StockService;
import pe.edu.tecsup.grifo.inventario.dto.MermaResponse;
import pe.edu.tecsup.grifo.inventario.dto.StockResponse;
import pe.edu.tecsup.grifo.reporte.dto.Reporte;
import pe.edu.tecsup.grifo.reporte.dto.SerieDeVentas;

/**
 * Reportes diario, semanal y mensual (docs/v2/backend.md 4.7). Todo sale de consultas SQL sobre
 * los datos base: no se guarda ningún total (docs/arquitectura.md, decisión 7). Las ventas cuentan
 * por su fecha; las cajas, por su cierre; los comprobantes, por su fecha de emisión.
 */
@Service
public class ReporteService {

    private static final BigDecimal CERO = BigDecimal.ZERO.setScale(2);
    // Los fragmentos que se concatenan empiezan con espacio: un text block pierde el espacio final.
    private static final String FILTRO_VENTA =
            " v.fecha_hora >= ? AND v.fecha_hora < ? AND (?::smallint IS NULL OR c.estacion_id = ?)";

    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final EstacionService estaciones;
    private final StockService stock;
    private final MermaService mermas;

    public ReporteService(JdbcTemplate jdbc, EntityManager em, EstacionService estaciones, StockService stock,
            MermaService mermas) {
        this.jdbc = jdbc;
        this.em = em;
        this.estaciones = estaciones;
        this.stock = stock;
        this.mermas = mermas;
    }

    @Transactional(readOnly = true)
    public Reporte generar(Periodo periodo, Short estacionId) {
        // Las consultas son SQL directo: lo pendiente de escribir en esta transacción debe estar en la base.
        em.flush();
        String estacionCodigo = null;
        if (estacionId != null) {
            Estacion estacion = estaciones.activa(estacionId);
            estacionCodigo = estacion.getCodigo();
        }
        Object[] filtro = {periodo.desde(), periodo.hasta(), estacionId, estacionId};
        Reporte.Ventas ventas = ventas(filtro);
        Reporte.Combustible combustible = combustible(filtro);
        return new Reporte(
                new Reporte.PeriodoInfo(periodo.tipo(), periodo.clave(), periodo.primerDia(), periodo.ultimoDia(),
                        estacionId, estacionCodigo),
                ventas, comparacion(periodo.anterior(), estacionId, ventas, combustible), combustible,
                operadores(filtro), cajas(periodo, estacionId),
                inventario(periodo, estacionId), comprobantes(filtro));
    }

    /**
     * Ventas vigentes por día de Lima y estación, en una sola consulta: los totales de cada día salen
     * de las ventas y los volúmenes, del detalle agrupado por unidad. El rango lo valida el controlador.
     */
    @Transactional(readOnly = true)
    public List<SerieDeVentas.PuntoDeSerie> serie(LocalDate desde, LocalDate hasta, Short estacionId) {
        em.flush();
        validarEstacion(estacionId);
        record Clave(LocalDate fecha, short estacionId, String estacionCodigo, long ventas, BigDecimal total) {
        }
        Map<Clave, List<Volumen>> filas = new LinkedHashMap<>();
        jdbc.query("""
                WITH dia AS (
                    SELECT (v.fecha_hora AT TIME ZONE 'America/Lima')::date AS fecha, c.estacion_id,
                           count(*) AS ventas, sum(v.total) AS total
                    FROM venta v JOIN turno_caja c ON c.id = v.turno_caja_id
                    WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND v.fecha_hora < ?
                      AND (?::smallint IS NULL OR c.estacion_id = ?)
                    GROUP BY 1, 2),
                unidad AS (
                    SELECT (v.fecha_hora AT TIME ZONE 'America/Lima')::date AS fecha, c.estacion_id,
                           p.unidad, sum(d.cantidad) AS cantidad
                    FROM venta_detalle d JOIN venta v ON v.id = d.venta_id
                    JOIN turno_caja c ON c.id = v.turno_caja_id JOIN producto p ON p.id = d.producto_id
                    WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND v.fecha_hora < ?
                      AND (?::smallint IS NULL OR c.estacion_id = ?)
                    GROUP BY 1, 2, 3)
                SELECT dia.fecha, dia.estacion_id, e.codigo, dia.ventas, dia.total, unidad.unidad, unidad.cantidad
                FROM dia JOIN estacion e ON e.id = dia.estacion_id
                LEFT JOIN unidad ON unidad.fecha = dia.fecha AND unidad.estacion_id = dia.estacion_id
                ORDER BY dia.fecha, dia.estacion_id""",
                rs -> {
                    Clave clave = new Clave(rs.getObject("fecha", LocalDate.class), rs.getShort("estacion_id"),
                            rs.getString("codigo"), rs.getLong("ventas"), rs.getBigDecimal("total"));
                    List<Volumen> volumenes = filas.computeIfAbsent(clave, k -> new ArrayList<>());
                    if (rs.getString("unidad") != null) {
                        volumenes.add(new Volumen(rs.getString("unidad"), rs.getBigDecimal("cantidad")));
                    }
                }, desde.atStartOfDay(Fechas.ZONA).toOffsetDateTime(),
                hasta.plusDays(1).atStartOfDay(Fechas.ZONA).toOffsetDateTime(), estacionId, estacionId,
                desde.atStartOfDay(Fechas.ZONA).toOffsetDateTime(),
                hasta.plusDays(1).atStartOfDay(Fechas.ZONA).toOffsetDateTime(), estacionId, estacionId);
        return filas.entrySet().stream()
                .map(f -> new SerieDeVentas.PuntoDeSerie(f.getKey().fecha(), f.getKey().estacionId(),
                        f.getKey().estacionCodigo(), f.getKey().ventas(), f.getKey().total(),
                        Volumen.sumar(f.getValue().stream())))
                .toList();
    }

    /** Igual que generar(): una estación que no existe da 404 y una inactiva, 422. */
    private void validarEstacion(Short estacionId) {
        if (estacionId != null) {
            estaciones.activa(estacionId);
        }
    }

    /**
     * Ventas vigentes por día de Lima entre todas las estaciones (o la elegida): así la app no suma dinero. Una
     * consulta agrupada; los volúmenes salen del detalle agrupado por unidad.
     */
    @Transactional(readOnly = true)
    public List<SerieDeVentas.TotalDeDia> totalesPorDia(LocalDate desde, LocalDate hasta, Short estacionId) {
        em.flush();
        validarEstacion(estacionId);
        record Clave(LocalDate fecha, long ventas, BigDecimal total) {
        }
        Map<Clave, List<Volumen>> filas = new LinkedHashMap<>();
        OffsetDateTime inicio = desde.atStartOfDay(Fechas.ZONA).toOffsetDateTime();
        OffsetDateTime fin = hasta.plusDays(1).atStartOfDay(Fechas.ZONA).toOffsetDateTime();
        jdbc.query("""
                WITH dia AS (
                    SELECT (v.fecha_hora AT TIME ZONE 'America/Lima')::date AS fecha, count(*) AS ventas, sum(v.total) AS total
                    FROM venta v JOIN turno_caja c ON c.id = v.turno_caja_id
                    WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND v.fecha_hora < ?
                      AND (?::smallint IS NULL OR c.estacion_id = ?)
                    GROUP BY 1),
                unidad AS (
                    SELECT (v.fecha_hora AT TIME ZONE 'America/Lima')::date AS fecha, p.unidad, sum(d.cantidad) AS cantidad
                    FROM venta_detalle d JOIN venta v ON v.id = d.venta_id
                    JOIN turno_caja c ON c.id = v.turno_caja_id JOIN producto p ON p.id = d.producto_id
                    WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND v.fecha_hora < ?
                      AND (?::smallint IS NULL OR c.estacion_id = ?)
                    GROUP BY 1, 2)
                SELECT dia.fecha, dia.ventas, dia.total, unidad.unidad, unidad.cantidad
                FROM dia LEFT JOIN unidad ON unidad.fecha = dia.fecha
                ORDER BY dia.fecha""",
                rs -> {
                    Clave clave = new Clave(rs.getObject("fecha", LocalDate.class), rs.getLong("ventas"), rs.getBigDecimal("total"));
                    List<Volumen> volumenes = filas.computeIfAbsent(clave, k -> new ArrayList<>());
                    if (rs.getString("unidad") != null) {
                        volumenes.add(new Volumen(rs.getString("unidad"), rs.getBigDecimal("cantidad")));
                    }
                }, inicio, fin, estacionId, estacionId, inicio, fin, estacionId, estacionId);
        return filas.entrySet().stream()
                .map(f -> new SerieDeVentas.TotalDeDia(f.getKey().fecha(), f.getKey().ventas(), f.getKey().total(),
                        Volumen.sumar(f.getValue().stream())))
                .toList();
    }

    private Reporte.Ventas ventas(Object[] filtro) {
        Map<String, Object> fila = jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE v.estado = 'EMITIDA') AS cantidad,
                       count(*) FILTER (WHERE v.estado = 'ANULADA') AS anuladas,
                       COALESCE(sum(v.total) FILTER (WHERE v.estado = 'EMITIDA'), 0) AS total,
                       COALESCE(sum(v.subtotal) FILTER (WHERE v.estado = 'EMITIDA'), 0) AS gravada,
                       COALESCE(sum(v.igv) FILTER (WHERE v.estado = 'EMITIDA'), 0) AS igv
                FROM venta v JOIN turno_caja c ON c.id = v.turno_caja_id WHERE """ + FILTRO_VENTA, filtro);
        Map<String, BigDecimal> porMedio = ceros("EFECTIVO", "TARJETA", "BILLETERA", "CREDITO");
        jdbc.query("""
                SELECT p.medio_pago AS clave, sum(p.monto) AS monto
                FROM pago_venta p JOIN venta v ON v.id = p.venta_id JOIN turno_caja c ON c.id = v.turno_caja_id
                WHERE v.estado = 'EMITIDA' AND """ + FILTRO_VENTA + " GROUP BY p.medio_pago",
                rs -> {
                    porMedio.put(rs.getString("clave"), rs.getBigDecimal("monto"));
                }, filtro);
        Map<String, BigDecimal> porComprobante = ceros("BOLETA", "FACTURA");
        jdbc.query("""
                SELECT CASE k.tipo WHEN '01' THEN 'FACTURA' ELSE 'BOLETA' END AS clave, sum(k.total) AS monto
                FROM comprobante k JOIN venta v ON v.id = k.venta_id JOIN turno_caja c ON c.id = v.turno_caja_id
                WHERE v.estado = 'EMITIDA' AND k.tipo IN ('01', '03') AND k.estado <> 'RECHAZADO' AND """
                + FILTRO_VENTA + " GROUP BY k.tipo",
                rs -> {
                    porComprobante.put(rs.getString("clave"), rs.getBigDecimal("monto"));
                }, filtro);
        long cantidad = numero(fila, "cantidad");
        BigDecimal total = (BigDecimal) fila.get("total");
        BigDecimal ticketPromedio = cantidad == 0 ? null
                : total.divide(BigDecimal.valueOf(cantidad), 2, RoundingMode.HALF_UP);
        return new Reporte.Ventas(cantidad, numero(fila, "anuladas"), total,
                (BigDecimal) fila.get("gravada"), (BigDecimal) fila.get("igv"), porMedio, porComprobante,
                ticketPromedio);
    }

    private Reporte.Comparacion comparacion(Periodo anterior, Short estacionId, Reporte.Ventas ventas,
            Reporte.Combustible combustible) {
        Map<String, Object> fila = jdbc.queryForMap("""
                SELECT count(*) AS cantidad, COALESCE(sum(v.total), 0) AS total, COALESCE(sum(g.galones), 0) AS galones
                FROM venta v JOIN turno_caja c ON c.id = v.turno_caja_id
                LEFT JOIN (SELECT venta_id, sum(cantidad) AS galones FROM venta_detalle GROUP BY venta_id) g
                       ON g.venta_id = v.id
                WHERE v.estado = 'EMITIDA' AND""" + FILTRO_VENTA, anterior.desde(), anterior.hasta(), estacionId,
                estacionId);
        BigDecimal total = (BigDecimal) fila.get("total");
        BigDecimal galones = (BigDecimal) fila.get("galones");
        List<Volumen> anteriores = jdbc.query("""
                SELECT p.unidad, sum(d.cantidad) AS cantidad
                FROM venta_detalle d JOIN venta v ON v.id = d.venta_id JOIN turno_caja c ON c.id = v.turno_caja_id
                JOIN producto p ON p.id = d.producto_id
                WHERE v.estado = 'EMITIDA' AND""" + FILTRO_VENTA + " GROUP BY p.unidad",
                (rs, i) -> new Volumen(rs.getString("unidad"), rs.getBigDecimal("cantidad")),
                anterior.desde(), anterior.hasta(), estacionId, estacionId);
        List<Volumen> volumenesAnterior = Volumen.sumar(anteriores.stream());
        // Por unidad: gal y m³ no se comparan entre sí. Solo hay variación si antes hubo de esa unidad.
        List<Reporte.VariacionDeVolumen> porUnidad = combustible.volumenes().stream()
                .flatMap(actual -> volumenesAnterior.stream().filter(v -> v.unidad().equals(actual.unidad())).findFirst()
                        .map(antes -> variacion(actual.cantidad(), antes.cantidad()))
                        .map(cambio -> new Reporte.VariacionDeVolumen(actual.unidad(), cambio)).stream())
                .toList();
        return new Reporte.Comparacion(anterior.clave(), numero(fila, "cantidad"), total, galones,
                variacion(ventas.total(), total), variacion(combustible.galones(), galones), volumenesAnterior, porUnidad);
    }

    /** Cambio porcentual a 1 decimal; null si no hay base para comparar. */
    private static BigDecimal variacion(BigDecimal actual, BigDecimal anterior) {
        if (anterior.signum() == 0) {
            return null;
        }
        return actual.subtract(anterior).multiply(BigDecimal.valueOf(100))
                .divide(anterior, 1, RoundingMode.HALF_UP);
    }

    private Reporte.Combustible combustible(Object[] filtro) {
        String base = " " + """
                FROM venta_detalle d JOIN venta v ON v.id = d.venta_id JOIN turno_caja c ON c.id = v.turno_caja_id
                JOIN producto p ON p.id = d.producto_id
                WHERE v.estado = 'EMITIDA' AND """ + FILTRO_VENTA;
        List<Reporte.Producto> porProducto = jdbc.query("""
                SELECT p.codigo, p.nombre, p.unidad, sum(d.cantidad) AS galones, sum(d.importe) AS importe """ + base
                + " GROUP BY p.codigo, p.nombre, p.unidad ORDER BY p.codigo",
                (rs, i) -> new Reporte.Producto(rs.getString("codigo"), rs.getString("nombre"),
                        rs.getBigDecimal("galones"), rs.getBigDecimal("importe"), rs.getString("unidad")), filtro);
        List<Reporte.Manguera> porManguera = jdbc.query("""
                SELECT m.id, e.codigo AS estacion, i.codigo AS isla, s.codigo AS surtidor, m.numero, p.nombre, p.unidad,
                       sum(d.cantidad) AS galones, sum(d.importe) AS importe """ + base.replace(
                        "JOIN producto p ON p.id = d.producto_id", """
                        JOIN producto p ON p.id = d.producto_id JOIN despacho de ON de.id = d.despacho_id
                        JOIN manguera m ON m.id = de.manguera_id JOIN surtidor s ON s.id = m.surtidor_id
                        JOIN isla i ON i.id = s.isla_id JOIN estacion e ON e.id = i.estacion_id""")
                + " GROUP BY m.id, e.codigo, i.codigo, s.codigo, m.numero, p.nombre, p.unidad ORDER BY e.codigo, i.codigo, s.codigo, m.numero",
                (rs, i) -> new Reporte.Manguera(rs.getInt("id"), rs.getString("estacion"), rs.getString("isla"),
                        rs.getString("surtidor"), rs.getShort("numero"), rs.getString("nombre"),
                        rs.getBigDecimal("galones"), rs.getBigDecimal("importe"), rs.getString("unidad")), filtro);
        BigDecimal galones = porProducto.stream().map(Reporte.Producto::galones)
                .reduce(BigDecimal.ZERO.setScale(3), BigDecimal::add);
        return new Reporte.Combustible(galones, porProducto, porManguera,
                Volumen.sumar(porProducto.stream().map(p -> new Volumen(p.unidad(), p.galones()))));
    }

    private List<Reporte.Operador> operadores(Object[] filtro) {
        Map<Integer, List<Volumen>> volumenes = new LinkedHashMap<>();
        jdbc.query("""
                SELECT c.operador_id, p.unidad, sum(d.cantidad) AS cantidad
                FROM venta_detalle d JOIN venta v ON v.id = d.venta_id JOIN turno_caja c ON c.id = v.turno_caja_id
                JOIN producto p ON p.id = d.producto_id
                WHERE v.estado = 'EMITIDA' AND """ + FILTRO_VENTA + " GROUP BY c.operador_id, p.unidad",
                rs -> {
                    volumenes.computeIfAbsent(rs.getInt("operador_id"), k -> new ArrayList<>())
                            .add(new Volumen(rs.getString("unidad"), rs.getBigDecimal("cantidad")));
                }, filtro);
        return jdbc.query("""
                SELECT u.id, u.username, COALESCE(tr.nombres || ' ' || tr.apellidos, u.username) AS nombre,
                       count(*) AS ventas, sum(v.total) AS total,
                       COALESCE(sum(g.galones), 0) AS galones,
                       string_agg(DISTINCT t.codigo, ',' ORDER BY t.codigo) AS terminales
                FROM venta v JOIN turno_caja c ON c.id = v.turno_caja_id JOIN usuario u ON u.id = c.operador_id
                LEFT JOIN trabajador tr ON tr.id = u.trabajador_id
                JOIN terminal t ON t.id = v.terminal_id
                LEFT JOIN (SELECT venta_id, sum(cantidad) AS galones FROM venta_detalle GROUP BY venta_id) g
                       ON g.venta_id = v.id
                WHERE v.estado = 'EMITIDA' AND """ + FILTRO_VENTA + " GROUP BY u.id, u.username, tr.nombres, tr.apellidos ORDER BY u.username",
                (rs, i) -> new Reporte.Operador(rs.getInt("id"), rs.getString("username"), rs.getString("nombre"),
                        rs.getLong("ventas"),
                        rs.getBigDecimal("total"), rs.getBigDecimal("galones"),
                        Arrays.asList(rs.getString("terminales").split(",")),
                        Volumen.sumar(volumenes.getOrDefault(rs.getInt("id"), List.of()).stream())), filtro);
    }

    private Reporte.Cajas cajas(Periodo periodo, Short estacionId) {
        List<Reporte.Cierre> cierres = jdbc.query("""
                SELECT c.id, u.username, c.fecha, t.nombre AS turno, c.efectivo_esperado, c.efectivo_contado, c.diferencia
                FROM turno_caja c JOIN usuario u ON u.id = c.operador_id JOIN turno t ON t.id = c.turno_id
                WHERE c.estado = 'CERRADO' AND c.cerrado_en >= ? AND c.cerrado_en < ?
                  AND (?::smallint IS NULL OR c.estacion_id = ?)
                ORDER BY c.cerrado_en""",
                (rs, i) -> new Reporte.Cierre(rs.getInt("id"), rs.getString("username"),
                        rs.getObject("fecha", LocalDate.class), rs.getString("turno"),
                        rs.getBigDecimal("efectivo_esperado"), rs.getBigDecimal("efectivo_contado"),
                        rs.getBigDecimal("diferencia")),
                periodo.desde(), periodo.hasta(), estacionId, estacionId);
        Long abiertas = jdbc.queryForObject("""
                SELECT count(*) FROM turno_caja c WHERE c.estado = 'ABIERTO' AND c.abierto_en < ?
                  AND (?::smallint IS NULL OR c.estacion_id = ?)""", Long.class, periodo.hasta(), estacionId,
                estacionId);
        BigDecimal diferencia = cierres.stream().map(Reporte.Cierre::diferencia).reduce(CERO, BigDecimal::add);
        return new Reporte.Cajas(cierres.size(), abiertas, diferencia, cierres);
    }

    /** Stock al cierre del periodo (o ahora, si el periodo no terminó) y la merma de su último día. */
    private List<Reporte.Tanque> inventario(Periodo periodo, Short estacionId) {
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        LocalDate dia = periodo.ultimoDia().isAfter(hoy) ? hoy : periodo.ultimoDia();
        OffsetDateTime corte = periodo.hasta().isAfter(Fechas.ahora()) ? Fechas.ahora() : periodo.hasta();
        return stock.listar(true, estacionId).stream().map(t -> {
            StockResponse alCorte = stock.calcularStock(t.tanqueId(), corte);
            MermaResponse merma = mermas.calcularMerma(t.tanqueId(), dia);
            return new Reporte.Tanque(t.tanqueId(), t.tanque(), t.producto(), alCorte.stockGal(), alCorte.nivel(),
                    merma.calculada(), merma.medidoGal(), merma.mermaGal(), merma.porcentaje());
        }).toList();
    }

    private Reporte.Comprobantes comprobantes(Object[] filtro) {
        String desde = """
                FROM comprobante k JOIN serie_comprobante s ON s.id = k.serie_id
                WHERE k.fecha_emision >= ? AND k.fecha_emision < ? AND (?::smallint IS NULL OR s.estacion_id = ?)""";
        Map<String, Long> porEstado = new LinkedHashMap<>();
        for (String estado : new String[] {"PENDIENTE", "ENVIADO", "ACEPTADO", "OBSERVADO", "RECHAZADO", "ANULADO"}) {
            porEstado.put(estado, 0L);
        }
        jdbc.query("SELECT k.estado, count(*) AS cantidad " + desde + " AND k.tipo IN ('01', '03') GROUP BY k.estado",
                rs -> {
                    porEstado.put(rs.getString("estado"), rs.getLong("cantidad"));
                }, filtro);
        Map<String, Object> notas = jdbc.queryForMap("SELECT count(*) AS cantidad, COALESCE(sum(k.total), 0) AS total "
                + desde + " AND k.tipo = '07' AND k.estado <> 'RECHAZADO'", filtro);
        List<Reporte.Rechazado> rechazados = jdbc.query("SELECT k.serie, k.numero, k.tipo, k.total, k.mensaje_respuesta "
                + desde + " AND k.estado = 'RECHAZADO' ORDER BY k.fecha_emision",
                (rs, i) -> new Reporte.Rechazado(rs.getString("serie") + "-" + String.format("%08d", rs.getInt("numero")),
                        rs.getString("tipo"), rs.getBigDecimal("total"), rs.getString("mensaje_respuesta")), filtro);
        return new Reporte.Comprobantes(porEstado, numero(notas, "cantidad"), (BigDecimal) notas.get("total"),
                rechazados);
    }

    private static Map<String, BigDecimal> ceros(String... claves) {
        Map<String, BigDecimal> mapa = new LinkedHashMap<>();
        for (String clave : claves) {
            mapa.put(clave, CERO);
        }
        return mapa;
    }

    private static long numero(Map<String, Object> fila, String columna) {
        return ((Number) fila.get(columna)).longValue();
    }
}
