package pe.edu.tecsup.grifo.monitoreo;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.caja.CajaService;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.estacion.dto.EstacionDtos.EstacionResponse;
import pe.edu.tecsup.grifo.inventario.StockService;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.CajaAbierta;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.ComprobantesEnVivo;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.Hoy;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.TanqueEnVivo;
import pe.edu.tecsup.grifo.monitoreo.dto.EstacionEnVivo.TerminalActiva;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalResponse;

/**
 * Estado en vivo de las estaciones para la app del dueño (docs/v2/backend.md 4.8): ventas de hoy,
 * quién tiene caja abierta y en qué terminal está, niveles de los tanques y la cola de SUNAT.
 */
@Service
public class MonitoreoService {

    /** Un comprobante que lleva más que esto en cola merece una alerta. */
    static final Duration COLA_DEMORADA = Duration.ofMinutes(30);
    /** Una caja abierta más tiempo que esto probablemente se olvidó cerrar. */
    static final Duration CAJA_LARGA = Duration.ofHours(12);

    private final EstacionService estaciones;
    private final CajaService cajas;
    private final TerminalService terminales;
    private final StockService stock;
    private final JdbcTemplate jdbc;
    private final EntityManager em;

    public MonitoreoService(EstacionService estaciones, CajaService cajas, TerminalService terminales,
            StockService stock, JdbcTemplate jdbc, EntityManager em) {
        this.estaciones = estaciones;
        this.cajas = cajas;
        this.terminales = terminales;
        this.stock = stock;
        this.jdbc = jdbc;
        this.em = em;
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

    private EstacionEnVivo enVivo(EstacionResponse estacion, Sesion sesion) {
        Short id = estacion.id();
        OffsetDateTime ahora = Fechas.ahora();
        OffsetDateTime inicioDelDia = LocalDate.now(Fechas.ZONA).atStartOfDay(Fechas.ZONA).toOffsetDateTime();

        Map<String, Object> hoy = jdbc.queryForMap("""
                SELECT count(*) AS ventas, COALESCE(sum(v.total), 0) AS total, max(v.fecha_hora) AS ultima,
                       COALESCE((SELECT sum(d.cantidad) FROM venta_detalle d JOIN venta v2 ON v2.id = d.venta_id
                                 JOIN turno_caja c2 ON c2.id = v2.turno_caja_id
                                 WHERE v2.estado = 'EMITIDA' AND v2.fecha_hora >= ? AND c2.estacion_id = ?), 0) AS galones
                FROM venta v JOIN turno_caja c ON c.id = v.turno_caja_id
                WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND c.estacion_id = ?""",
                inicioDelDia, id, inicioDelDia, id);
        OffsetDateTime ultima = enPeru(hoy.get("ultima"));

        List<TerminalResponse> equipos = terminales.listar(id).stream().filter(TerminalResponse::activo).toList();
        Map<String, String> dondeEsta = equipos.stream().filter(t -> t.ocupante() != null)
                .collect(Collectors.toMap(t -> t.ocupante().username(), TerminalResponse::codigo, (a, b) -> a));

        List<CajaAbierta> abiertas = cajas.listar(null, "ABIERTO", id, null, sesion).stream()
                .map(c -> new CajaAbierta(c.id(), c.operador(), c.abiertoEn(), dondeEsta.get(c.operador()),
                        c.resumen().ventas(), c.resumen().total(), c.efectivoEsperado()))
                .toList();
        List<TanqueEnVivo> tanques = stock.listar(true, id).stream()
                .map(t -> new TanqueEnVivo(t.tanqueId(), t.tanque(), t.producto(), t.stockGal(), t.porcentaje(),
                        t.nivel()))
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
        tanques.stream().filter(t -> !"NORMAL".equals(t.nivel()))
                .forEach(t -> alertas.add("Tanque " + t.tanque() + " (" + t.producto() + ") en nivel " + t.nivel()
                        + ": " + t.stockGal().toPlainString() + " gal"));
        if (comprobantes.rechazadosHoy() > 0) {
            alertas.add(comprobantes.rechazadosHoy() + " comprobante(s) rechazado(s) hoy");
        }
        if (comprobantes.colaDesde() != null && comprobantes.colaDesde().plus(COLA_DEMORADA).isBefore(ahora)) {
            alertas.add(comprobantes.enCola() + " comprobante(s) sin enviar a SUNAT desde hace más de 30 minutos");
        }
        abiertas.stream().filter(c -> c.desde().plus(CAJA_LARGA).isBefore(ahora))
                .forEach(c -> alertas.add("La caja de " + c.operador() + " lleva más de 12 horas abierta"));

        return new EstacionEnVivo(id, estacion.codigo(), estacion.nombre(),
                new Hoy(((Number) hoy.get("ventas")).longValue(), (BigDecimal) hoy.get("total"),
                        (BigDecimal) hoy.get("galones"), ultima),
                abiertas,
                equipos.stream().map(t -> new TerminalActiva(t.id(), t.codigo(), t.nombre(), t.islaCodigo(),
                        t.ocupante() == null ? null : t.ocupante().username())).toList(),
                tanques, comprobantes, alertas, ahora);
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
