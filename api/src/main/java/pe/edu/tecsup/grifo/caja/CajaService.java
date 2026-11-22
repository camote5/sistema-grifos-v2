package pe.edu.tecsup.grifo.caja;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.aviso.EventosDeOperacion;
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.CajaResponse;
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.MovimientoRequest;
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.MovimientoResponse;
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.ResumenCaja;
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.TerminalUsada;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.comun.Volumen;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.terminal.SesionTerminalRepository;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.turno.Turno;
import pe.edu.tecsup.grifo.turno.TurnoRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Caja por operador (docs/v2/backend.md 4.6). El operador la abre desde una terminal con su fondo
 * inicial; vende en cualquier terminal de esa estación; el administrador la cierra contando el
 * efectivo. El resumen se calcula siempre desde las ventas: no se guarda hasta el cierre.
 */
@Service
public class CajaService {

    private static final String[] MEDIOS = {"EFECTIVO", "TARJETA", "BILLETERA", "CREDITO"};

    private final TurnoCajaRepository cajas;
    private final MovimientoCajaRepository movimientos;
    private final TurnoRepository turnos;
    private final UsuarioRepository usuarios;
    private final TerminalService terminales;
    private final SesionTerminalRepository sesiones;
    private final JdbcTemplate jdbc;
    private final EntityManager em;
    private final ApplicationEventPublisher eventos;

    public CajaService(TurnoCajaRepository cajas, MovimientoCajaRepository movimientos, TurnoRepository turnos,
            UsuarioRepository usuarios, TerminalService terminales, SesionTerminalRepository sesiones,
            JdbcTemplate jdbc, EntityManager em, ApplicationEventPublisher eventos) {
        this.cajas = cajas;
        this.movimientos = movimientos;
        this.turnos = turnos;
        this.usuarios = usuarios;
        this.terminales = terminales;
        this.sesiones = sesiones;
        this.jdbc = jdbc;
        this.em = em;
        this.eventos = eventos;
    }

    private void avisar(TurnoCaja caja) {
        eventos.publishEvent(new EventosDeOperacion.CajaCambiada(caja.getId(), caja.getEstacion().getId(),
                caja.getOperador().getId(), caja.getEstado()));
    }

    /** El operador abre su caja desde la terminal; queda en la estación de esa terminal. */
    @Transactional
    public CajaResponse abrir(Sesion sesion, BigDecimal montoInicial) {
        SesionTerminal enTerminal = terminales.sesionVigente(sesion);
        enTerminal.getTerminal().getEstacion().verificarQueNoEsteBloqueada();
        Usuario operador = enTerminal.getUsuario();
        cajas.abiertaDe(operador.getId()).ifPresent(abierta -> {
            throw new DatoDuplicadoException("Ya tienes una caja abierta en la estación "
                    + abierta.getEstacion().getCodigo() + "; pide al administrador que la cierre");
        });
        OffsetDateTime ahora = Fechas.ahora();
        TurnoCaja caja = cajas.save(new TurnoCaja(operador, enTerminal.getTerminal().getEstacion(),
                turnoDe(ahora.toLocalTime()), ahora.toLocalDate(), ahora, montoInicial));
        avisar(caja);
        return respuesta(caja);
    }

    /** La caja abierta del usuario, si tiene (para el panel de la terminal). */
    @Transactional(readOnly = true)
    public Optional<CajaResponse> abiertaDe(Integer usuarioId) {
        return cajas.abiertaDe(usuarioId).map(this::respuesta);
    }

    /** La caja abierta de quien pregunta. */
    @Transactional(readOnly = true)
    public CajaResponse actual(Sesion sesion) {
        return respuesta(cajas.abiertaDe(sesion.usuarioId())
                .orElseThrow(() -> new RecursoNoEncontradoException("No tienes una caja abierta")));
    }

    /** Cajas con filtros. Un operador solo ve las suyas. */
    @Transactional(readOnly = true)
    public List<CajaResponse> listar(LocalDate fecha, String estado, Short estacionId, Integer operadorId,
            Sesion sesion) {
        Integer operador = "OPERADOR".equals(sesion.rol()) ? sesion.usuarioId() : operadorId;
        return cajas.buscar(fecha, estado, estacionId, operador).stream().map(this::respuesta).toList();
    }

    @Transactional(readOnly = true)
    public CajaResponse buscar(Integer id, Sesion sesion) {
        TurnoCaja caja = obtener(id);
        verificarAcceso(caja, sesion);
        return respuesta(caja);
    }

    /**
     * El operador entrega su caja al terminar el turno, declarando el efectivo. Desde ese momento
     * ya no vende; el administrador cuenta y la cierra.
     */
    @Transactional
    public CajaResponse entregar(Sesion sesion, BigDecimal declarado, String observacion) {
        TurnoCaja caja = abiertaParaVender(sesion.usuarioId())
                .orElseThrow(() -> new RecursoNoEncontradoException("No tienes una caja abierta"));
        caja.entregar(declarado, observacion == null || observacion.isBlank() ? null : observacion.trim(),
                Fechas.ahora());
        avisar(caja);
        return respuesta(caja);
    }

    /** El administrador cierra la caja con el efectivo contado; la diferencia queda registrada. */
    @Transactional
    public CajaResponse cerrar(Integer id, BigDecimal efectivoContado, String observacion, Sesion sesion) {
        TurnoCaja caja = cajas.paraCerrar(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la caja " + id));
        ResumenCaja resumen = resumen(caja);
        Usuario administrador = usuarios.getReferenceById(sesion.usuarioId());
        caja.cerrar(resumen.efectivoEsperado(), efectivoContado, administrador,
                observacion == null || observacion.isBlank() ? null : observacion.trim(), Fechas.ahora());
        avisar(caja);
        return respuesta(caja);
    }

    /** Ingreso o egreso de efectivo en una caja abierta: lo registra su operador o el administrador. */
    @Transactional
    public CajaResponse registrarMovimiento(Integer id, MovimientoRequest solicitud, Sesion sesion) {
        TurnoCaja caja = cajas.paraCerrar(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la caja " + id));
        verificarAcceso(caja, sesion);
        if (!caja.estaAbierta()) {
            throw new ReglaDeNegocioException("La caja " + id + " ya no está abierta");
        }
        movimientos.save(new MovimientoCaja(caja, solicitud.tipo(), solicitud.monto(), solicitud.motivo().trim(),
                Fechas.ahora(), sesion.usuarioId()));
        return respuesta(caja);
    }

    /** La caja abierta del operador, bloqueada para registrar una venta (la usa VentaService). */
    @Transactional
    public Optional<TurnoCaja> abiertaParaVender(Integer operadorId) {
        return cajas.abiertaParaVender(operadorId);
    }

    // ---------- cálculo ----------

    /** Calculado desde las ventas, los pagos y los movimientos de la caja. */
    ResumenCaja resumen(TurnoCaja caja) {
        em.flush();
        Integer id = caja.getId();
        Map<String, Object> fila = jdbc.queryForMap("""
                SELECT (SELECT count(*) FROM venta v WHERE v.turno_caja_id = ? AND v.estado = 'EMITIDA') AS ventas,
                       (SELECT count(*) FROM venta v WHERE v.turno_caja_id = ? AND v.estado = 'ANULADA') AS anuladas,
                       (SELECT COALESCE(sum(v.total), 0) FROM venta v
                         WHERE v.turno_caja_id = ? AND v.estado = 'EMITIDA') AS total,
                       (SELECT COALESCE(sum(d.cantidad), 0) FROM venta_detalle d JOIN venta v ON v.id = d.venta_id
                         WHERE v.turno_caja_id = ? AND v.estado = 'EMITIDA') AS galones,
                       (SELECT COALESCE(sum(m.monto), 0) FROM movimiento_caja m
                         WHERE m.turno_caja_id = ? AND m.tipo = 'INGRESO') AS ingresos,
                       (SELECT COALESCE(sum(m.monto), 0) FROM movimiento_caja m
                         WHERE m.turno_caja_id = ? AND m.tipo = 'EGRESO') AS egresos
                """, id, id, id, id, id, id);
        Map<String, BigDecimal> porMedio = new LinkedHashMap<>();
        for (String medio : MEDIOS) {
            porMedio.put(medio, BigDecimal.ZERO.setScale(2));
        }
        jdbc.query("""
                SELECT p.medio_pago, sum(p.monto) AS monto FROM pago_venta p JOIN venta v ON v.id = p.venta_id
                WHERE v.turno_caja_id = ? AND v.estado = 'EMITIDA' GROUP BY p.medio_pago""",
                rs -> {
                    porMedio.put(rs.getString("medio_pago"), rs.getBigDecimal("monto"));
                }, id);
        BigDecimal ingresos = (BigDecimal) fila.get("ingresos");
        BigDecimal egresos = (BigDecimal) fila.get("egresos");
        BigDecimal esperado = caja.getMontoInicial().add(porMedio.get("EFECTIVO")).add(ingresos).subtract(egresos);
        List<Volumen> volumenes = jdbc.query("""
                SELECT p.unidad, sum(d.cantidad) AS cantidad FROM venta_detalle d JOIN venta v ON v.id = d.venta_id
                JOIN producto p ON p.id = d.producto_id
                WHERE v.turno_caja_id = ? AND v.estado = 'EMITIDA' GROUP BY p.unidad""",
                (rs, i) -> new Volumen(rs.getString("unidad"), rs.getBigDecimal("cantidad")), id);
        return new ResumenCaja(((Number) fila.get("ventas")).longValue(), ((Number) fila.get("anuladas")).longValue(),
                (BigDecimal) fila.get("total"), (BigDecimal) fila.get("galones"), porMedio, ingresos, egresos,
                esperado, Volumen.sumar(volumenes.stream()));
    }

    private CajaResponse respuesta(TurnoCaja caja) {
        OffsetDateTime hasta = caja.getCerradoEn() != null ? caja.getCerradoEn()
                : caja.getEntregadoEn() != null ? caja.getEntregadoEn() : Fechas.ahora();
        List<TerminalUsada> usadas = sesiones.buscar(caja.getAbiertoEn(), hasta.plusNanos(1000),
                        caja.getOperador().getId(), null, caja.getEstacion().getId()).stream()
                .map(s -> new TerminalUsada(s.getTerminal().getId(), s.getTerminal().getCodigo(),
                        s.getTerminal().getNombre(), Fechas.enPeru(s.getInicio()), Fechas.enPeru(s.getFin())))
                .toList()
                .reversed();
        List<MovimientoResponse> movs = movimientos.findByCajaIdOrderByFechaHora(caja.getId()).stream()
                .map(MovimientoResponse::de).toList();
        return CajaResponse.de(caja, resumen(caja), usadas, movs);
    }

    private void verificarAcceso(TurnoCaja caja, Sesion sesion) {
        if ("OPERADOR".equals(sesion.rol()) && !caja.getOperador().getId().equals(sesion.usuarioId())) {
            throw new AccesoDenegadoException("Solo puedes ver tu propia caja");
        }
    }

    private Turno turnoDe(LocalTime hora) {
        return turnos.findAll().stream().filter(t -> t.incluye(hora)).findFirst()
                .orElseThrow(() -> new IllegalStateException("Ningún turno cubre la hora " + hora));
    }

    private TurnoCaja obtener(Integer id) {
        return cajas.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe la caja " + id));
    }
}
