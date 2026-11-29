package pe.edu.tecsup.grifo.monitoreo;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.caja.CajaService;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.facturacion.ComprobanteService;
import pe.edu.tecsup.grifo.facturacion.dto.EnviosSunatDtos.EnviosSunatResponse;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.comun.Volumen;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EstacionResponse;
import pe.edu.tecsup.grifo.inventario.StockService;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.CajaAbierta;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.ComprobantesEnVivo;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.Hoy;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.IslaEnVivo;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.TanqueEnVivo;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.TerminalActiva;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.VentaReciente;
import pe.edu.tecsup.grifo.monitoreo.dto.ResumenEjecutivo;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalResponse;

/**
 * Estado en vivo de las estaciones para la app del dueño y el panel del administrador
 * (docs/v2/backend.md 4.8): ventas de hoy contra ayer, islas y quién trabaja en cada una, cajas,
 * tanques, últimas ventas y la cola de SUNAT, con alertas.
 */
@Service
public class MonitoreoService {

    /** Un comprobante que lleva más que esto en cola merece una alerta. */
    static final Duration COLA_DEMORADA = Duration.ofMinutes(60);
    /** Una caja abierta más tiempo que esto probablemente se olvidó cerrar. */
    static final Duration CAJA_LARGA = Duration.ofHours(12);
    static final String[] MEDIOS = {"EFECTIVO", "TARJETA", "BILLETERA", "CREDITO"};
    /** Ventas de hoy: el detalle se suma solo de las ventas del día (no agrupa toda la historia). */
    static final String SQL_HOY = """
            SELECT count(*) AS ventas, COALESCE(sum(v.total), 0) AS total, max(v.fecha_hora) AS ultima,
                   COALESCE(sum(g.galones), 0) AS galones
            FROM venta v JOIN turno_caja c ON c.id = v.turno_caja_id
            LEFT JOIN LATERAL (SELECT sum(d.cantidad) AS galones FROM venta_detalle d WHERE d.venta_id = v.id) g ON true
            WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND c.estacion_id = ?""";
    private static final BigDecimal CERO = BigDecimal.ZERO.setScale(2);

    private final EstacionService estaciones;
    private final CajaService cajas;
    private final TerminalService terminales;
    private final StockService stock;
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final ComprobanteService envios;

    public MonitoreoService(EstacionService estaciones, CajaService cajas, TerminalService terminales,
            StockService stock, JdbcTemplate jdbc, EntityManager em, ComprobanteService envios) {
        this.estaciones = estaciones;
        this.cajas = cajas;
        this.terminales = terminales;
        this.stock = stock;
        this.jdbc = jdbc;
        this.em = em;
        this.envios = envios;
    }

    /** Plazos por vencer, dudas, firmas y certificado de los envíos a SUNAT (docs/v2/backend.md 4.8). */
    static List<String> alertasDeEnvio(EnviosSunatResponse e) {
        List<String> alertas = new ArrayList<>();
        if (!e.vencenPronto().isEmpty()) {
            alertas.add(e.vencenPronto().size() + " comprobante(s) vencen su plazo de envío a SUNAT en menos de 24 horas");
        }
        if (!e.vencidos().isEmpty()) {
            alertas.add(e.vencidos().size() + " comprobante(s) ya vencieron su plazo de envío a SUNAT");
        }
        if (e.enDuda() > 0) {
            alertas.add(e.enDuda() + " comprobante(s) en duda ante SUNAT: no se pudo confirmar si llegaron");
        }
        if (e.sinFirmar() > 0) {
            alertas.add(e.sinFirmar() + " comprobante(s) sin firmar: revisa el certificado digital");
        }
        if (e.faltanDatosEmpresa()) {
            alertas.add("Faltan los datos de la empresa emisora: no se pueden emitir comprobantes");
        }
        if (e.faltaCertificado()) {
            alertas.add("No hay certificado digital válido: los comprobantes no se pueden firmar");
        } else if (e.certificadoVence() != null) {
            long dias = Duration.between(Fechas.ahora(), e.certificadoVence()).toDays();
            if (dias <= 30) {
                alertas.add("El certificado digital vence en " + Math.max(dias, 0) + " día(s)");
            }
        }
        return alertas;
    }

    @Transactional(readOnly = true)
    public List<EstacionEnVivo> todas(Sesion sesion) {
        em.flush();
        return estaciones.listar(true).stream().map(e -> enVivo(e, sesion)).toList();
    }

    @Transactional(readOnly = true)
    public EstacionEnVivo una(Short estacionId, Sesion sesion) {
        em.flush();
        return estaciones.listar(false).stream().filter(e -> e.id().equals(estacionId)).findFirst()
                .map(e -> enVivo(e, sesion))
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la estación " + estacionId));
    }

    /** El consolidado de todas las estaciones activas, con su detalle. */
    @Transactional(readOnly = true)
    public ResumenEjecutivo resumen(Sesion sesion) {
        List<EstacionEnVivo> detalle = todas(sesion);
        Map<String, BigDecimal> porMedio = ceros();
        detalle.forEach(e -> e.hoy().porMedioDePago().forEach((medio, monto) -> porMedio.merge(medio, monto,
                BigDecimal::add)));
        BigDecimal total = sumar(detalle.stream().map(e -> e.hoy().total()).toList());
        BigDecimal ayer = sumar(detalle.stream().map(e -> e.hoy().ayerMismaHora()).toList());
        return new ResumenEjecutivo(LocalDate.now(Fechas.ZONA), detalle.size(),
                detalle.stream().filter(EstacionEnVivo::bloqueada).count(),
                detalle.stream().flatMap(e -> e.islas().stream()).filter(i -> i.activa() && i.surtidoresOperativos() > 0)
                        .count(),
                detalle.stream().mapToLong(e -> e.islas().size()).sum(),
                detalle.stream().mapToLong(e -> e.hoy().ventas()).sum(), total,
                detalle.stream().map(e -> e.hoy().galones()).reduce(BigDecimal.ZERO.setScale(3), BigDecimal::add),
                porMedio, ayer, variacion(total, ayer), detalle.stream().mapToLong(e -> e.alertas().size()).sum(),
                detalle, Fechas.ahora(), Volumen.sumar(detalle.stream().flatMap(e -> e.hoy().volumenes().stream())));
    }

    private EstacionEnVivo enVivo(EstacionResponse estacion, Sesion sesion) {
        Short id = estacion.id();
        OffsetDateTime ahora = Fechas.ahora();
        OffsetDateTime inicioDelDia = LocalDate.now(Fechas.ZONA).atStartOfDay(Fechas.ZONA).toOffsetDateTime();

        Hoy hoy = hoy(id, inicioDelDia, ahora);
        List<TerminalResponse> equipos = terminales.listar(id).stream().filter(TerminalResponse::activo).toList();
        Map<String, String> dondeEsta = equipos.stream().filter(t -> t.ocupante() != null)
                .collect(Collectors.toMap(t -> t.ocupante().username(), TerminalResponse::codigo, (a, b) -> a));
        Map<String, List<String>> operadoresPorIsla = equipos.stream()
                .filter(t -> t.ocupante() != null && t.islaCodigo() != null)
                .collect(Collectors.groupingBy(TerminalResponse::islaCodigo,
                        Collectors.mapping(t -> t.ocupante().nombre(), Collectors.toList())));

        List<CajaAbierta> abiertas = cajas.listar(null, "ABIERTO", id, null, sesion).stream()
                .map(c -> new CajaAbierta(c.id(), c.operador(), c.operadorNombre(), c.abiertoEn(), c.turno(),
                        dondeEsta.get(c.operador()), c.resumen().ventas(), c.resumen().total(), c.efectivoEsperado()))
                .toList();
        long porCerrar = jdbc.queryForObject("SELECT count(*) FROM turno_caja WHERE estacion_id = ? AND estado = 'ENTREGADO'",
                Long.class, id);
        List<TanqueEnVivo> tanques = stock.listar(true, id).stream()
                .map(t -> new TanqueEnVivo(t.tanqueId(), t.tanque(), t.producto(), t.stockGal(), t.capacidadGal(),
                        t.porcentaje(), t.nivel(), t.unidad()))
                .toList();
        Map<String, Object> cola = jdbc.queryForMap("""
                SELECT count(*) FILTER (WHERE k.estado IN ('PENDIENTE', 'ENVIADO')) AS en_cola,
                       count(*) FILTER (WHERE k.estado = 'RECHAZADO' AND k.fecha_emision >= ?) AS rechazados,
                       min(k.fecha_emision) FILTER (WHERE k.estado IN ('PENDIENTE', 'ENVIADO')) AS desde
                FROM comprobante k JOIN serie_comprobante s ON s.id = k.serie_id WHERE s.estacion_id = ?""",
                inicioDelDia, id);
        ComprobantesEnVivo comprobantes = new ComprobantesEnVivo(((Number) cola.get("en_cola")).longValue(),
                ((Number) cola.get("rechazados")).longValue(), enPeru(cola.get("desde")));

        List<String> alertas = new ArrayList<>();
        if (estacion.bloqueada()) {
            alertas.add("Estación bloqueada: " + estacion.bloqueoMotivo());
        }
        tanques.stream().filter(t -> !"NORMAL".equals(t.nivel()))
                .forEach(t -> alertas.add(t.producto() + " (" + t.tanque() + ")" + (t.stockGal().signum() <= 0
                        // el stock es teórico (recibido menos despachado): en 0 o negativo suele faltar una recepción
                        ? " sin stock según el sistema: revisa si falta registrar una recepción"
                        : " al " + t.porcentaje().toPlainString() + " %: nivel "
                                + ("CRITICO".equals(t.nivel()) ? "crítico" : "bajo"))));
        if (comprobantes.rechazadosHoy() > 0) {
            alertas.add(comprobantes.rechazadosHoy() + " comprobante(s) rechazado(s) hoy");
        }
        if (comprobantes.colaDesde() != null && comprobantes.colaDesde().plus(COLA_DEMORADA).isBefore(ahora)) {
            alertas.add(comprobantes.enCola() + " comprobante(s) sin enviar a SUNAT desde hace más de 1 hora");
        }
        alertas.addAll(alertasDeEnvio(envios.envios(id)));
        long lineasSuspendidas = jdbc.queryForObject("SELECT count(*) FROM cliente WHERE estado_linea = 'SUSPENDIDA' "
                + "AND estado_por_sistema AND activo", Long.class);
        if (lineasSuspendidas > 0) {
            alertas.add(lineasSuspendidas + " línea(s) de crédito suspendida(s) por falta de pago");
        }
        abiertas.stream().filter(c -> c.desde().plus(CAJA_LARGA).isBefore(ahora))
                .forEach(c -> alertas.add("La caja de " + c.operadorNombre() + " lleva más de 12 horas abierta"));
        if (porCerrar > 0) {
            alertas.add(porCerrar + " caja(s) entregada(s) esperan el cierre del administrador");
        }
        long documentosInexistentes = jdbc.queryForObject("""
                SELECT count(*) FROM comprobante k JOIN serie_comprobante s ON s.id = k.serie_id
                WHERE s.estacion_id = ? AND k.cliente_verificacion = 'NO_EXISTE' AND k.fecha_emision >= ?""",
                Long.class, id, inicioDelDia.minusDays(7));
        if (documentosInexistentes > 0) {
            alertas.add(documentosInexistentes + " comprobante(s) de la última semana se emitieron a un documento "
                    + "que RENIEC o SUNAT no reconoce");
        }

        return new EstacionEnVivo(id, estacion.codigo(), estacion.nombre(), estacion.bloqueada(),
                estacion.bloqueoMotivo(), hoy, islas(id, inicioDelDia, operadoresPorIsla), abiertas, porCerrar,
                equipos.stream().map(t -> new TerminalActiva(t.id(), t.codigo(), t.nombre(), t.islaCodigo(),
                        t.ocupante() == null ? null : t.ocupante().username(),
                        t.ocupante() == null ? null : t.ocupante().nombre(),
                        t.ocupante() != null && t.ocupante().pendiente())).toList(),
                tanques, ultimasVentas(id), comprobantes, alertas, ahora);
    }

    private Hoy hoy(Short id, OffsetDateTime inicioDelDia, OffsetDateTime ahora) {
        Map<String, Object> fila = jdbc.queryForMap(SQL_HOY, inicioDelDia, id);
        Map<String, BigDecimal> porMedio = ceros();
        jdbc.query("""
                SELECT p.medio_pago, sum(p.monto) AS monto FROM pago_venta p JOIN venta v ON v.id = p.venta_id
                JOIN turno_caja c ON c.id = v.turno_caja_id
                WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND c.estacion_id = ? GROUP BY p.medio_pago""",
                rs -> {
                    porMedio.put(rs.getString("medio_pago"), rs.getBigDecimal("monto"));
                }, inicioDelDia, id);
        BigDecimal ayer = jdbc.queryForObject("""
                SELECT COALESCE(sum(v.total), 0) FROM venta v JOIN turno_caja c ON c.id = v.turno_caja_id
                WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND v.fecha_hora < ? AND c.estacion_id = ?""",
                BigDecimal.class, inicioDelDia.minusDays(1), ahora.minusDays(1), id);
        BigDecimal total = (BigDecimal) fila.get("total");
        List<Volumen> volumenes = jdbc.query("""
                SELECT p.unidad, sum(d.cantidad) AS cantidad FROM venta_detalle d JOIN venta v ON v.id = d.venta_id
                JOIN turno_caja c ON c.id = v.turno_caja_id JOIN producto p ON p.id = d.producto_id
                WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND c.estacion_id = ? GROUP BY p.unidad""",
                (rs, i) -> new Volumen(rs.getString("unidad"), rs.getBigDecimal("cantidad")), inicioDelDia, id);
        return new Hoy(((Number) fila.get("ventas")).longValue(), total, (BigDecimal) fila.get("galones"), porMedio,
                ayer, variacion(total, ayer), enPeru(fila.get("ultima")), Volumen.sumar(volumenes.stream()));
    }

    private List<IslaEnVivo> islas(Short id, OffsetDateTime inicioDelDia, Map<String, List<String>> operadores) {
        return jdbc.query("""
                SELECT i.id, i.codigo, i.nombre, i.activo,
                       (SELECT count(*) FROM surtidor s WHERE s.isla_id = i.id) AS surtidores,
                       (SELECT count(*) FROM surtidor s WHERE s.isla_id = i.id AND s.activo
                          AND EXISTS (SELECT 1 FROM manguera m WHERE m.surtidor_id = s.id AND m.activo)) AS operativos,
                       COALESCE(sum(d.monto), 0) AS total, COALESCE(sum(d.galones), 0) AS galones
                FROM isla i
                LEFT JOIN surtidor s ON s.isla_id = i.id
                LEFT JOIN manguera m ON m.surtidor_id = s.id
                LEFT JOIN despacho d ON d.manguera_id = m.id AND d.fecha_hora >= ?
                     AND EXISTS (SELECT 1 FROM venta_detalle vd JOIN venta v ON v.id = vd.venta_id
                                 WHERE vd.despacho_id = d.id AND v.estado = 'EMITIDA')
                WHERE i.estacion_id = ?
                GROUP BY i.id, i.codigo, i.nombre, i.activo ORDER BY i.codigo""",
                (rs, n) -> new IslaEnVivo(rs.getShort("id"), rs.getString("codigo"), rs.getString("nombre"),
                        rs.getBoolean("activo"), rs.getLong("surtidores"), rs.getLong("operativos"),
                        operadores.getOrDefault(rs.getString("codigo"), List.of()), rs.getBigDecimal("total"),
                        rs.getBigDecimal("galones")),
                inicioDelDia, id);
    }

    private List<VentaReciente> ultimasVentas(Short id) {
        return jdbc.query("""
                SELECT v.id, v.fecha_hora, v.total, v.estado,
                       (SELECT string_agg(DISTINCT p.nombre, ', ') FROM venta_detalle vd
                          JOIN producto p ON p.id = vd.producto_id WHERE vd.venta_id = v.id) AS productos,
                       (SELECT sum(vd.cantidad) FROM venta_detalle vd WHERE vd.venta_id = v.id) AS galones,
                       (SELECT CASE WHEN count(DISTINCT p.unidad) = 1 THEN max(p.unidad) END
                          FROM venta_detalle vd JOIN producto p ON p.id = vd.producto_id
                          WHERE vd.venta_id = v.id) AS unidad,
                       (SELECT CASE WHEN count(*) > 1 THEN 'MIXTO' ELSE max(p.medio_pago) END
                          FROM pago_venta p WHERE p.venta_id = v.id) AS medio,
                       (SELECT i.codigo FROM venta_detalle vd JOIN despacho d ON d.id = vd.despacho_id
                          JOIN manguera m ON m.id = d.manguera_id JOIN surtidor s ON s.id = m.surtidor_id
                          JOIN isla i ON i.id = s.isla_id WHERE vd.venta_id = v.id LIMIT 1) AS isla,
                       COALESCE(t.nombres || ' ' || t.apellidos, u.username) AS operador,
                       k.serie || '-' || lpad(k.numero::text, 8, '0') AS comprobante, k.estado AS estado_comprobante
                FROM venta v JOIN turno_caja c ON c.id = v.turno_caja_id JOIN usuario u ON u.id = c.operador_id
                LEFT JOIN trabajador t ON t.id = u.trabajador_id
                LEFT JOIN comprobante k ON k.venta_id = v.id AND k.tipo IN ('01', '03') AND k.estado <> 'RECHAZADO'
                WHERE c.estacion_id = ?
                ORDER BY v.fecha_hora DESC, v.id DESC LIMIT 10""",
                (rs, n) -> new VentaReciente(rs.getLong("id"), enPeru(rs.getObject("fecha_hora")), rs.getString("isla"),
                        rs.getString("operador"), rs.getString("productos"), rs.getBigDecimal("galones"),
                        rs.getBigDecimal("total"), rs.getString("medio"), rs.getString("comprobante"),
                        rs.getString("estado_comprobante"), rs.getString("estado"), rs.getString("unidad")),
                id);
    }

    /** Cambio porcentual a 1 decimal; null si no hay base para comparar. */
    static BigDecimal variacion(BigDecimal actual, BigDecimal anterior) {
        if (anterior == null || anterior.signum() == 0) {
            return null;
        }
        return actual.subtract(anterior).multiply(BigDecimal.valueOf(100)).divide(anterior, 1, RoundingMode.HALF_UP);
    }

    private static Map<String, BigDecimal> ceros() {
        Map<String, BigDecimal> mapa = new LinkedHashMap<>();
        for (String medio : MEDIOS) {
            mapa.put(medio, CERO);
        }
        return mapa;
    }

    private static BigDecimal sumar(List<BigDecimal> montos) {
        return montos.stream().reduce(CERO, BigDecimal::add);
    }

    /** El driver devuelve timestamptz como Timestamp u OffsetDateTime según cómo se lea. */
    private static OffsetDateTime enPeru(Object instante) {
        return switch (instante) {
            case null -> null;
            case Timestamp t -> t.toInstant().atZone(Fechas.ZONA).toOffsetDateTime();
            case OffsetDateTime o -> Fechas.enPeru(o);
            default -> throw new IllegalStateException("Fecha inesperada: " + instante.getClass());
        };
    }
}
