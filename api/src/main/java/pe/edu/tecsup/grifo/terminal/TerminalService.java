package pe.edu.tecsup.grifo.terminal;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Secretos;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.isla.Isla;
import pe.edu.tecsup.grifo.isla.IslaRepository;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.ActivacionResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.CredencialResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.OcupanteResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.SesionResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalActualizacion;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalRequest;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalResponse;
import pe.edu.tecsup.grifo.usuario.Usuario;

/** Terminales registradas, su activación y las sesiones que se abren en ellas (docs/v2/backend.md, 4.1 y 4.2). */
@Service
public class TerminalService {

    /** Cuánto dura un código de activación sin usar. */
    static final Duration VIGENCIA_ACTIVACION = Duration.ofMinutes(15);

    private final TerminalRepository terminales;
    private final SesionTerminalRepository sesiones;
    private final EstacionService estaciones;
    private final IslaRepository islas;
    private final Duration duracionToken;

    public TerminalService(TerminalRepository terminales, SesionTerminalRepository sesiones,
            EstacionService estaciones, IslaRepository islas, @Value("${grifo.jwt.duracion}") Duration duracionToken) {
        this.terminales = terminales;
        this.sesiones = sesiones;
        this.estaciones = estaciones;
        this.islas = islas;
        this.duracionToken = duracionToken;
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

    @Transactional
    public TerminalResponse crear(TerminalRequest solicitud) {
        Estacion estacion = estaciones.activa(solicitud.estacionId());
        String codigo = solicitud.codigo().trim().toUpperCase();
        if (terminales.existsByEstacionIdAndCodigo(estacion.getId(), codigo)) {
            throw new DatoDuplicadoException("La estación " + estacion.getCodigo()
                    + " ya tiene una terminal con el código " + codigo);
        }
        Isla isla = islaDe(estacion, solicitud.islaId());
        return respuesta(terminales.save(new Terminal(estacion, isla, codigo, solicitud.nombre().trim())));
    }

    /** Al desactivar una terminal se cierran las sesiones abiertas en ella. */
    @Transactional
    public TerminalResponse actualizar(Integer id, TerminalActualizacion cambios) {
        Terminal terminal = obtener(id);
        terminal.actualizar(cambios.nombre().trim(), islaDe(terminal.getEstacion(), cambios.islaId()),
                cambios.activo());
        if (!cambios.activo()) {
            OffsetDateTime ahora = Fechas.ahora();
            sesiones.abiertasEn(id).forEach(s -> s.cerrar(ahora, SesionTerminal.CERRADA_ADMIN));
        }
        return respuesta(terminal);
    }

    /**
     * Genera el código para activar el equipo. Un código nuevo invalida la credencial anterior:
     * así se reemplaza un equipo perdido o se reinstala el navegador.
     */
    @Transactional
    public ActivacionResponse generarActivacion(Integer id) {
        Terminal terminal = obtener(id);
        if (!terminal.estaActiva()) {
            throw new ReglaDeNegocioException("La terminal " + terminal.getCodigo() + " está inactiva");
        }
        String codigo = Secretos.codigoDeActivacion();
        OffsetDateTime vence = Fechas.ahora().plus(VIGENCIA_ACTIVACION);
        terminal.prepararActivacion(Secretos.sha256(codigo), vence);
        OffsetDateTime ahora = Fechas.ahora();
        sesiones.abiertasEn(id).forEach(s -> s.cerrar(ahora, SesionTerminal.CERRADA_ADMIN));
        return new ActivacionResponse(terminal.getId(), codigo, vence);
    }

    /** Canjea el código de activación por la credencial del equipo. El código sirve una sola vez. */
    @Transactional
    public CredencialResponse activar(String codigo) {
        String normalizado = codigo.trim().toUpperCase();
        Terminal terminal = terminales.findByActivacionHash(Secretos.sha256(normalizado))
                .orElseThrow(() -> new ReglaDeNegocioException("El código de activación no es válido"));
        OffsetDateTime ahora = Fechas.ahora();
        if (terminal.activacionVencida(ahora)) {
            throw new ReglaDeNegocioException("El código de activación venció; genera uno nuevo");
        }
        if (!terminal.estaActiva() || !terminal.getEstacion().estaActiva()) {
            throw new ReglaDeNegocioException("La terminal " + terminal.getCodigo() + " o su estación están inactivas");
        }
        String credencial = Secretos.credencial();
        terminal.activar(Secretos.sha256(credencial), ahora);
        return new CredencialResponse(respuesta(terminal), credencial);
    }

    // ---------- sesiones ----------

    /** La terminal de una credencial, solo si está activada, activa y su estación también. */
    @Transactional(readOnly = true)
    public Optional<Terminal> porCredencial(String credencial) {
        return terminales.findByCredencialHash(Secretos.sha256(credencial))
                .filter(t -> t.estaActiva() && t.getEstacion().estaActiva());
    }

    /**
     * Abre la sesión del usuario en la terminal. Si tenía otra abierta, aquí o en otra terminal,
     * se cierra antes: un usuario trabaja en un solo lugar a la vez.
     */
    @Transactional
    public SesionTerminal abrirSesion(Usuario usuario, Terminal terminal) {
        OffsetDateTime ahora = Fechas.ahora();
        sesiones.abiertaDe(usuario.getId()).ifPresent(anterior -> {
            anterior.cerrar(ahora, SesionTerminal.REEMPLAZADA);
            // Se escribe ya: el índice único de sesiones abiertas no admite dos a la vez.
            sesiones.saveAndFlush(anterior);
        });
        return sesiones.save(new SesionTerminal(usuario, terminal, ahora));
    }

    /** Cierra la sesión al salir. Si ya estaba cerrada no hace nada. */
    @Transactional
    public void cerrarSesion(Long sesionId, Integer usuarioId) {
        sesiones.findById(sesionId)
                .filter(s -> s.getUsuario().getId().equals(usuarioId) && s.estaAbierta())
                .ifPresent(s -> s.cerrar(Fechas.ahora(), SesionTerminal.SALIDA));
    }

    /** Al desactivar un usuario o su trabajador, deja de estar en cualquier terminal. */
    @Transactional
    public void cerrarSesionesDe(Integer usuarioId) {
        sesiones.abiertaDe(usuarioId).ifPresent(s -> s.cerrar(Fechas.ahora(), SesionTerminal.CERRADA_ADMIN));
    }

    /** El administrador saca a un usuario de una terminal. */
    @Transactional
    public SesionResponse cerrarPorAdministrador(Long sesionId) {
        SesionTerminal sesion = sesiones.findById(sesionId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sesión " + sesionId));
        if (sesion.estaAbierta()) {
            sesion.cerrar(Fechas.ahora(), SesionTerminal.CERRADA_ADMIN);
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

    // ---------- apoyo ----------

    /** Abierta y con un token que todavía no vence: alguien está trabajando ahí. */
    boolean vigente(SesionTerminal s) {
        return s.estaAbierta() && s.getInicio().plus(duracionToken).isAfter(Fechas.ahora());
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
