package pe.edu.tecsup.grifo.terminal;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.auth.SesionesDeNavegador;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Secretos;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.isla.Isla;
import pe.edu.tecsup.grifo.isla.IslaRepository;
import pe.edu.tecsup.grifo.jornada.JornadaService;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.CredencialResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.OcupanteResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.SesionResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.SolicitudResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalActualizacion;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalResponse;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/** Terminales registradas, su activación y las sesiones que se abren en ellas (docs/v2/backend.md, 4.1 y 4.2). */
@Service
public class TerminalService {

    static final int DIAS_POR_DEFECTO = 7;
    static final int MAXIMO_DE_DIAS = 31;

    private final TerminalRepository terminales;
    private final SesionTerminalRepository sesiones;
    private final EstacionService estaciones;
    private final IslaRepository islas;
    private final Duration duracionToken;
    private final boolean aprobarIngresos;
    private final ApplicationEventPublisher eventos;
    private final JornadaService jornadas;
    private final RegistroDeIngresosRechazados rechazos;
    private final UsuarioRepository usuarios;
    private final SesionesDeNavegador renovaciones;

    public TerminalService(TerminalRepository terminales, SesionTerminalRepository sesiones,
            EstacionService estaciones, IslaRepository islas, @Value("${grifo.jwt.duracion}") Duration duracionToken,
            @Value("${grifo.terminales.aprobar-ingresos}") boolean aprobarIngresos,
            ApplicationEventPublisher eventos, JornadaService jornadas, RegistroDeIngresosRechazados rechazos,
            UsuarioRepository usuarios, SesionesDeNavegador renovaciones) {
        this.terminales = terminales;
        this.sesiones = sesiones;
        this.estaciones = estaciones;
        this.islas = islas;
        this.duracionToken = duracionToken;
        this.aprobarIngresos = aprobarIngresos;
        this.eventos = eventos;
        this.jornadas = jornadas;
        this.rechazos = rechazos;
        this.usuarios = usuarios;
        this.renovaciones = renovaciones;
    }

    // ---------- administración ----------

    @Transactional(readOnly = true)
    public List<TerminalResponse> listar(Short estacionId) {
        return terminales.findAll().stream()
                .filter(t -> estacionId == null || t.getEstacion().getId().equals(estacionId))
                .sorted(Comparator.comparing((Terminal t) -> t.getEstacion().getCodigo())
                        .thenComparing(Terminal::getCodigo))
                .map(this::respuesta)
                .toList();
    }

    @Transactional(readOnly = true)
    public TerminalResponse buscar(Integer id) {
        return respuesta(obtener(id));
    }

    /** Al desactivar una terminal se cierran las sesiones abiertas en ella. */
    @Transactional
    public TerminalResponse actualizar(Integer id, TerminalActualizacion cambios) {
        Terminal terminal = obtener(id);
        Isla isla = islaDe(terminal.getEstacion(), cambios.islaId());
        if (terminal.getNumero() != null && (isla == null || !isla.getId().equals(terminal.getIsla().getId()))) {
            throw new ReglaDeNegocioException("La terminal " + terminal.getCodigo() + " es de la isla "
                    + terminal.getIsla().getCodigo() + " y no cambia de isla");
        }
        terminal.actualizar(cambios.nombre().trim(), isla,
                cambios.activo());
        if (!cambios.activo()) {
            OffsetDateTime ahora = Fechas.ahora();
            cerrarAbiertasEn(id, ahora);
        }
        return respuesta(terminal);
    }

    /**
     * El equipo canjeó el código de una solicitud aprobada (ActivacionDeEquipos): la terminal recibe
     * una credencial nueva, la del equipo anterior deja de servir y sus sesiones abiertas se cierran.
     */
    @Transactional
    public CredencialResponse activarEquipo(Terminal terminal) {
        OffsetDateTime ahora = Fechas.ahora();
        cerrarAbiertasEn(terminal.getId(), ahora);
        String credencial = Secretos.credencial();
        terminal.activar(Secretos.sha256(credencial), ahora);
        return new CredencialResponse(respuesta(terminal), credencial);
    }

    /** El administrador desvinculó el equipo (ActivacionDeEquipos): sin credencial y sin sesiones abiertas. */
    @Transactional
    public TerminalResponse desvincularEquipo(Terminal terminal, OffsetDateTime ahora) {
        cerrarAbiertasEn(terminal.getId(), ahora);
        terminal.desvincular();
        sesiones.flush();
        return respuesta(terminal);
    }

    /** Cierra las sesiones abiertas de la terminal y revoca las cookies del navegador de cada una. */
    private void cerrarAbiertasEn(Integer terminalId, OffsetDateTime ahora) {
        sesiones.abiertasEn(terminalId).forEach(s -> {
            s.cerrar(ahora, SesionTerminal.CERRADA_ADMIN);
            renovaciones.revocarDeSesionTerminal(s.getId());
        });
    }

    // ---------- sesiones ----------

    /** La terminal de una credencial, solo si está activada, activa y su estación también. */
    @Transactional(readOnly = true)
    public Optional<Terminal> porCredencial(String credencial) {
        return terminales.findByCredencialHash(Secretos.sha256(credencial))
                .filter(t -> t.estaActiva() && t.getEstacion().estaActiva());
    }

    /**
     * Abre la sesión del usuario en la terminal. Una cuenta no tiene dos sesiones vigentes: si ya
     * tiene una, aquí o en otra terminal, el ingreso se rechaza y queda registrado (4.14); si la que
     * tenía ya venció, se cierra como VENCIDA. El ingreso de un operador queda PENDIENTE hasta que el
     * administrador lo resuelve, y se le avisa en vivo. La sesión se suma a la jornada del operador.
     * El rechazo no marca la transacción: el ingreso con PIN la confirma igual para guardar sus intentos.
     */
    @Transactional(noRollbackFor = AccesoDenegadoException.class)
    public SesionTerminal abrirSesion(Usuario usuario, Terminal terminal) {
        OffsetDateTime ahora = Fechas.ahora();
        // Primero la cuenta, luego su sesión y su jornada: el mismo orden que el cierre automático.
        usuarios.bloquear(usuario.getId());
        sesiones.abiertaDe(usuario.getId()).ifPresent(anterior -> {
            if (vigente(anterior)) {
                String motivo = "Tu cuenta ya tiene una sesión abierta en la terminal "
                        + anterior.getTerminal().getCodigo() + ". Ciérrala o pide al administrador que la libere.";
                rechazos.registrar(usuario.getId(), terminal.getId(), motivo);
                throw new AccesoDenegadoException(motivo);
            }
            anterior.cerrar(anterior.vencimiento(duracionToken), SesionTerminal.VENCIDA);
            // Se escribe ya: el índice único de sesiones abiertas no admite dos a la vez.
            sesiones.saveAndFlush(anterior);
        });
        boolean pendiente = aprobarIngresos && "OPERADOR".equals(usuario.getRol().getCodigo());
        SesionTerminal nueva = new SesionTerminal(usuario, terminal, ahora,
                pendiente ? SesionTerminal.PENDIENTE : SesionTerminal.APROBADA);
        nueva.venceEl(ahora.plus(duracionToken));
        SesionTerminal sesion = sesiones.save(nueva);
        jornadas.alAbrirSesion(sesion);
        if (pendiente) {
            eventos.publishEvent(new EventosDeIngreso.Solicitado(SolicitudResponse.de(sesion)));
        }
        return sesion;
    }

    /** Los ingresos que esperan la aprobación del administrador, de una estación o de todas. */
    @Transactional(readOnly = true)
    public List<SolicitudResponse> pendientes(Short estacionId) {
        return sesiones.pendientes(estacionId).stream().map(SolicitudResponse::de).toList();
    }

    /** El administrador aprueba el ingreso: el operador entra solo, sin volver a escribir su PIN. */
    @Transactional
    public SesionResponse aprobar(Long sesionId, Sesion administrador) {
        SesionTerminal sesion = pendiente(sesionId);
        sesion.aprobar(administrador.usuarioId(), Fechas.ahora());
        eventos.publishEvent(new EventosDeIngreso.Resuelto(sesionId, sesion.getUsuario().getId(),
                SesionTerminal.APROBADA, null));
        return SesionResponse.de(sesion, vigente(sesion));
    }

    /** El administrador rechaza el ingreso: la sesión se cierra y el operador ve el motivo. */
    @Transactional
    public SesionResponse rechazar(Long sesionId, String motivo, Sesion administrador) {
        SesionTerminal sesion = pendiente(sesionId);
        String texto = motivo == null || motivo.isBlank() ? null : motivo.trim();
        sesion.rechazar(administrador.usuarioId(), Fechas.ahora(), texto);
        jornadas.alRechazarSesion(sesion);
        renovaciones.revocarDeSesionTerminal(sesionId);
        eventos.publishEvent(new EventosDeIngreso.Resuelto(sesionId, sesion.getUsuario().getId(),
                SesionTerminal.RECHAZADA, texto));
        return SesionResponse.de(sesion, false);
    }

    /** Al renovar el token (aprobado el ingreso), la sesión vale la duración completa desde ahora. */
    @Transactional
    public void renovarVencimiento(SesionTerminal sesion) {
        sesiones.findById(sesion.getId()).ifPresent(s -> s.venceEl(Fechas.ahora().plus(duracionToken)));
    }

    /** La sesión del token, para renovarlo o para avisar al operador que espera. */
    @Transactional(readOnly = true)
    public SesionTerminal sesionDe(Sesion sesion) {
        return sesiones.findById(sesion.sesionId())
                .filter(s -> s.getUsuario().getId().equals(sesion.usuarioId()))
                .orElseThrow(() -> new AccesoDenegadoException("Tu sesión en esta terminal ya no existe"));
    }

    private SesionTerminal pendiente(Long sesionId) {
        SesionTerminal sesion = sesiones.findById(sesionId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sesión " + sesionId));
        if (!sesion.estaPendiente() || !sesion.estaAbierta()) {
            throw new ReglaDeNegocioException("Este ingreso ya fue resuelto o el operador salió");
        }
        return sesion;
    }

    /** Cierra la sesión al salir. Si ya estaba cerrada no hace nada. */
    @Transactional
    public void cerrarSesion(Long sesionId, Integer usuarioId) {
        sesiones.findById(sesionId)
                .filter(s -> s.getUsuario().getId().equals(usuarioId) && s.estaAbierta())
                .ifPresent(s -> {
                    s.cerrar(Fechas.ahora(), SesionTerminal.SALIDA);
                    renovaciones.revocarDeSesionTerminal(sesionId);
                });
    }

    /** Al desactivar un usuario o su trabajador, deja de estar en cualquier terminal. */
    @Transactional
    public void cerrarSesionesDe(Integer usuarioId) {
        sesiones.abiertaDe(usuarioId).ifPresent(s -> {
            s.cerrar(Fechas.ahora(), SesionTerminal.CERRADA_ADMIN);
            renovaciones.revocarDeSesionTerminal(s.getId());
        });
    }

    /** El administrador saca a un usuario de una terminal. */
    @Transactional
    public SesionResponse cerrarPorAdministrador(Long sesionId) {
        SesionTerminal sesion = sesiones.findById(sesionId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sesión " + sesionId));
        if (sesion.estaAbierta()) {
            sesion.cerrar(Fechas.ahora(), SesionTerminal.CERRADA_ADMIN);
            renovaciones.revocarDeSesionTerminal(sesionId);
        }
        return SesionResponse.de(sesion, false);
    }

    /**
     * La sesión de terminal con la que se hace una operación de caja. Debe estar abierta: si el
     * operador entró en otra terminal o el administrador la cerró, el token anterior ya no vende.
     */
    @Transactional(readOnly = true)
    public SesionTerminal sesionVigente(Sesion sesion) {
        if (!sesion.enTerminal()) {
            throw new AccesoDenegadoException("Esta operación se hace desde una terminal registrada");
        }
        SesionTerminal abierta = sesiones.findById(sesion.sesionId())
                .filter(s -> s.estaAbierta() && s.getUsuario().getId().equals(sesion.usuarioId()))
                .orElseThrow(() -> new AccesoDenegadoException(
                        "Tu sesión en esta terminal ya se cerró; vuelve a iniciar sesión"));
        if (!abierta.estaAprobada()) {
            throw new AccesoDenegadoException("Tu ingreso a esta terminal aún espera la aprobación del administrador");
        }
        if (!abierta.getTerminal().estaActiva()) {
            throw new AccesoDenegadoException("La terminal " + abierta.getTerminal().getCodigo() + " está inactiva");
        }
        return abierta;
    }

    /** Historial de sesiones de un día (hoy si no se indica): en qué terminal trabajó cada uno. */
    @Transactional(readOnly = true)
    public List<SesionResponse> historial(LocalDate fecha, Integer usuarioId, Integer terminalId, Short estacionId) {
        LocalDate dia = fecha != null ? fecha : LocalDate.now(Fechas.ZONA);
        OffsetDateTime desde = dia.atStartOfDay(Fechas.ZONA).toOffsetDateTime();
        return sesiones.buscar(desde, desde.plusDays(1), usuarioId, terminalId, estacionId).stream()
                .map(s -> SesionResponse.de(s, vigente(s)))
                .toList();
    }

    /**
     * Los inicios de sesión de una terminal entre dos días (los dos incluidos), del más reciente al más
     * antiguo. Sin fechas, los últimos 7 días; como máximo 31 días a la vez.
     */
    @Transactional(readOnly = true)
    public List<SesionResponse> sesionesDe(Integer terminalId, LocalDate desde, LocalDate hasta) {
        Terminal terminal = obtener(terminalId);
        LocalDate fin = hasta != null ? hasta : LocalDate.now(Fechas.ZONA);
        LocalDate inicio = desde != null ? desde : fin.minusDays(DIAS_POR_DEFECTO - 1);
        if (inicio.isAfter(fin)) {
            throw new ReglaDeNegocioException("La fecha inicial va antes de la final");
        }
        if (inicio.plusDays(MAXIMO_DE_DIAS).isBefore(fin.plusDays(1))) {
            throw new ReglaDeNegocioException("Consulta hasta " + MAXIMO_DE_DIAS + " días a la vez");
        }
        return sesiones.buscar(inicio.atStartOfDay(Fechas.ZONA).toOffsetDateTime(),
                        fin.plusDays(1).atStartOfDay(Fechas.ZONA).toOffsetDateTime(), null, terminal.getId(), null)
                .stream().map(s -> SesionResponse.de(s, vigente(s))).toList();
    }

    // ---------- apoyo ----------

    /** Abierta y con un token que todavía no vence: alguien está trabajando ahí. */
    boolean vigente(SesionTerminal s) {
        return s.estaAbierta() && s.vencimiento(duracionToken).isAfter(Fechas.ahora());
    }

    private TerminalResponse respuesta(Terminal terminal) {
        OcupanteResponse ocupante = sesiones.abiertasEn(terminal.getId()).stream()
                .filter(this::vigente)
                .findFirst()
                .map(OcupanteResponse::de)
                .orElse(null);
        return TerminalResponse.de(terminal, ocupante);
    }

    private Isla islaDe(Estacion estacion, Short islaId) {
        if (islaId == null) {
            return null;
        }
        Isla isla = islas.findById(islaId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la isla " + islaId));
        if (!isla.getEstacion().getId().equals(estacion.getId())) {
            throw new ReglaDeNegocioException("La isla " + isla.getCodigo() + " no es de la estación "
                    + estacion.getCodigo());
        }
        return isla;
    }

    private Terminal obtener(Integer id) {
        return terminales.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la terminal " + id));
    }
}
