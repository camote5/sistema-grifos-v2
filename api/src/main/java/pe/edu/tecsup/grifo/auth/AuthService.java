package pe.edu.tecsup.grifo.auth;

import pe.edu.tecsup.grifo.central.DuenoDelCentro;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.auth.dto.LoginPinRequest;
import pe.edu.tecsup.grifo.auth.dto.LoginRequest;
import pe.edu.tecsup.grifo.auth.dto.OperadorDeTerminal;
import pe.edu.tecsup.grifo.auth.dto.TokenResponse;
import pe.edu.tecsup.grifo.auth.dto.UsuarioResponse;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.comun.CanalDeAcceso;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.terminal.Terminal;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalDeSesion;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Inicio de sesión (GRIFO-18), con sesión por terminal en la v2 (docs/v2/backend.md, 4.2). Las
 * cuentas se gestionan en UsuarioService.
 */
@Service
public class AuthService {

    /** Intentos fallidos seguidos de PIN antes de bloquearlo, y por cuánto tiempo. */
    static final int INTENTOS_DE_PIN = 5;
    static final Duration BLOQUEO_DE_PIN = Duration.ofMinutes(15);

    private final UsuarioRepository usuarios;
    private final RolRepository roles;
    private final PasswordEncoder passwordEncoder;
    private final IntentosDeLogin intentos;
    private final TokenService tokens;
    private final TerminalService terminales;
    private final SesionesDeNavegador sesionesDeNavegador;
    /** Vida del token de acceso del navegador, que se renueva con la cookie (V26). */
    private final Duration accesoNavegador;

    /**
     * Lo que responde un ingreso: el cuerpo y, solo para el navegador, la cookie de renovación (null si
     * no lleva cookie).
     */
    public record Ingreso(TokenResponse respuesta, SesionesDeNavegador.CookieNueva renovacion) {
    }

    // Hash de relleno: si el usuario no existe se compara igual contra algo, para que la
    // respuesta tarde lo mismo y no delate qué usuarios existen por el tiempo de respuesta.
    private final String hashDeRelleno;

    public AuthService(UsuarioRepository usuarios, RolRepository roles,
            PasswordEncoder passwordEncoder, TokenService tokens, TerminalService terminales,
            IntentosDeLogin intentos, SesionesDeNavegador sesionesDeNavegador,
            @Value("${grifo.sesion.acceso-navegador}") Duration accesoNavegador) {
        this.terminales = terminales;
        this.sesionesDeNavegador = sesionesDeNavegador;
        this.accesoNavegador = accesoNavegador;
        this.intentos = intentos;
        this.usuarios = usuarios;
        this.roles = roles;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.hashDeRelleno = passwordEncoder.encode("relleno-para-igualar-tiempos");
    }

    /**
     * Cinco contraseñas incorrectas seguidas bloquean ese nombre de usuario 15 minutos (V23), exista o no
     * la cuenta. La cuenta de fallos se guarda aunque la petición termine en error: por eso no se deshace
     * la transacción con esas excepciones. Con navegador, acceso corto y cookie de renovación (V26).
     */
    @Transactional(noRollbackFor = {CredencialesInvalidasException.class, DemasiadosIntentosException.class,
            AccesoDenegadoException.class})
    public Ingreso iniciarSesion(LoginRequest solicitud, boolean navegador, String canal) {
        String username = solicitud.username().trim().toLowerCase();
        OffsetDateTime ahora = Fechas.ahora();
        intentos.exigirSinBloqueo(username, ahora);
        // Una cuenta espejo del dueño del centro (4.20) no ingresa a la sede: se trata como si no existiera.
        Usuario usuario = DuenoDelCentro.esEspejo(username) ? null : usuarios.findByUsername(username).orElse(null);
        String hash = usuario != null ? usuario.getPasswordHash() : hashDeRelleno;
        boolean coincide = passwordEncoder.matches(solicitud.password(), hash);

        if (usuario == null || !coincide || !usuario.estaActivo()) {
            int quedan = intentos.fallar(username, ahora);
            if (quedan == 0) {
                throw new DemasiadosIntentosException(IntentosDeLogin.BLOQUEO.toMinutes());
            }
            throw quedan < 0 ? new CredencialesInvalidasException() : new CredencialesInvalidasException(
                    "Usuario o contraseña incorrectos. " + (quedan == 1 ? "Te queda 1 intento"
                            : "Te quedan " + quedan + " intentos"));
        }
        intentos.acertar(username);
        String rol = usuario.getRol().getCodigo();
        if (navegador && canal != null) {
            CanalDeAcceso.exigirRol(canal, rol);
        }
        boolean conTerminal = solicitud.terminal() != null && !solicitud.terminal().isBlank();
        // La cuenta de servicio de la IA nunca trabaja en una terminal.
        if (!conTerminal || "REPORTES".equals(rol)) {
            if ("OPERADOR".equals(rol)) {
                throw new AccesoDenegadoException("Los operadores inician sesión desde una terminal registrada");
            }
            return responder(usuario, null, navegador, canal);
        }
        Terminal terminal = terminales.porCredencial(solicitud.terminal().trim())
                .orElseThrow(() -> new AccesoDenegadoException(
                        "Este equipo no es una terminal activa; pide al administrador que lo active"));
        SesionTerminal sesion = terminales.abrirSesion(usuario, terminal);
        return responder(usuario, sesion, navegador, canal);
    }

    /** Los operadores que pueden entrar con PIN, para la pantalla de ingreso de la terminal. */
    @Transactional(readOnly = true)
    public List<OperadorDeTerminal> operadoresDeTerminal(String credencial) {
        terminalActiva(credencial);
        return usuarios.operadoresConPin().stream().map(OperadorDeTerminal::de)
                .sorted(Comparator.comparing(OperadorDeTerminal::nombre, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /**
     * Ingreso con PIN en una terminal activada (docs/v2/backend.md, 4.2). Abre la sesión de
     * terminal igual que el ingreso con contraseña. Los intentos fallidos se guardan aunque la
     * petición termine en error: por eso no se deshace la transacción con esas excepciones.
     */
    @Transactional(noRollbackFor = {CredencialesInvalidasException.class, AccesoDenegadoException.class})
    public Ingreso iniciarSesionConPin(LoginPinRequest solicitud, boolean navegador, String canal) {
        Terminal terminal = terminalActiva(solicitud.terminal());
        Usuario usuario = usuarios.findById(solicitud.usuarioId())
                .filter(u -> u.estaActivo() && u.tienePin() && "OPERADOR".equals(u.getRol().getCodigo()))
                .orElse(null);
        OffsetDateTime ahora = Fechas.ahora();
        if (usuario != null && usuario.pinBloqueado(ahora)) {
            throw pinBloqueado();
        }
        String hash = usuario != null ? usuario.getPinHash() : hashDeRelleno;
        boolean coincide = passwordEncoder.matches(solicitud.pin(), hash);
        if (usuario == null) {
            throw new CredencialesInvalidasException("PIN incorrecto");
        }
        if (!coincide) {
            int quedan = usuario.fallarPin(INTENTOS_DE_PIN, BLOQUEO_DE_PIN, ahora);
            if (quedan == 0) {
                throw pinBloqueado();
            }
            throw new CredencialesInvalidasException("PIN incorrecto. Te quedan " + quedan
                    + (quedan == 1 ? " intento" : " intentos"));
        }
        usuario.acertarPin();
        if (navegador && canal != null) {
            CanalDeAcceso.exigirRol(canal, usuario.getRol().getCodigo());
        }
        SesionTerminal sesion = terminales.abrirSesion(usuario, terminal);
        return responder(usuario, sesion, navegador, canal);
    }

    /**
     * Cuando el administrador aprueba el ingreso, la terminal cambia el token pendiente por uno de
     * trabajo sin que el operador vuelva a escribir su PIN (4.2). El navegador recibe aquí su cookie, una
     * sola vez y solo al cambiar un token pendiente: un token del navegador (nav) no se cambia por otro
     * aquí, ni por uno de 8 horas; se renueva con POST /auth/renovar-sesion (V26).
     *
     * @param navegador       la petición trae X-Grifo-Cliente: navegador
     * @param tokenNavegador  el token tiene el claim nav
     * @param tokenPendiente  el token tiene el claim pen
     */
    @Transactional
    public Ingreso renovar(Sesion sesion, boolean navegador, boolean tokenNavegador, boolean tokenPendiente,
            String canal) {
        if ((navegador || tokenNavegador) && !tokenPendiente) {
            throw new AccesoDenegadoException(
                    "En el navegador la sesión se renueva con POST /auth/renovar-sesion");
        }
        if (tokenNavegador && !navegador) {
            throw new AccesoDenegadoException("Este token es del navegador: envía la cabecera X-Grifo-Cliente");
        }
        if (!sesion.enTerminal()) {
            throw new ReglaDeNegocioException("Solo se renueva el token de una sesión de terminal");
        }
        SesionTerminal actual = terminales.sesionDe(sesion);
        if (SesionTerminal.RECHAZADA.equals(actual.getEstado())) {
            throw new AccesoDenegadoException("El administrador rechazó tu ingreso"
                    + (actual.getMotivoRechazo() == null ? "" : ": " + actual.getMotivoRechazo()));
        }
        if (!actual.estaAbierta()) {
            throw new AccesoDenegadoException("Tu sesión en esta terminal ya se cerró; vuelve a iniciar sesión");
        }
        if (actual.estaPendiente()) {
            throw new ReglaDeNegocioException("Tu ingreso aún espera la aprobación del administrador");
        }
        Usuario usuario = actual.getUsuario();
        if (!usuario.estaActivo()) {
            throw new CredencialesInvalidasException("Tu cuenta está desactivada; pide ayuda al administrador");
        }
        terminales.renovarVencimiento(actual);  // la sesión vale lo mismo que el token nuevo (4.14)
        return responder(usuario, actual, navegador, canal);
    }

    /**
     * Sale del navegador: revoca la familia de la cookie (si llegó) y cierra la sesión de terminal del
     * token (si la hay), en una sola transacción.
     */
    @Transactional
    public void salir(Sesion sesion, String cookie) {
        sesionesDeNavegador.revocarFamiliaDe(cookie);
        if (sesion.enTerminal()) {
            terminales.cerrarSesion(sesion.sesionId(), sesion.usuarioId());
        }
    }

    /**
     * Cambia la cookie de renovación del navegador por un acceso nuevo y la cookie siguiente (V26). Sin
     * transacción aquí: la rotación corre en las suyas (SesionesDeNavegador.rotar).
     */
    public Ingreso renovarSesion(String cookie, String canal) {
        if (cookie == null || cookie.isBlank()) {
            throw new CredencialesInvalidasException("Tu sesión venció; vuelve a iniciar sesión");
        }
        // El enlace se valida antes de gastar la cookie: con el enlace equivocado sigue sirviendo en el correcto.
        String rolDeLaCookie = sesionesDeNavegador.rolDe(cookie);
        if (rolDeLaCookie != null && canal != null) {
            CanalDeAcceso.exigirRol(canal, rolDeLaCookie);
        }
        SesionesDeNavegador.Renovada renovada = sesionesDeNavegador.rotar(cookie);
        SesionTerminal sesion = renovada.sesion();
        return new Ingreso(TokenResponse.bearer(tokens.emitir(renovada.usuario(), sesion, accesoNavegador, true, canal),
                accesoNavegador.toSeconds(), UsuarioResponse.de(renovada.usuario()),
                sesion == null ? null : TerminalDeSesion.de(sesion)),
                new SesionesDeNavegador.CookieNueva(renovada.nuevoValor(), renovada.venceEn()));
    }

    /**
     * Sin navegador, el token de siempre (8 horas) y sin cookie: la app móvil y la IA no cambian. Con
     * navegador el token lleva nav, y el acceso es corto con cookie de renovación, salvo un ingreso
     * pendiente: su token solo sirve para esperar, dura como hoy y la cookie llega al cambiarlo ya
     * aprobado (4.2).
     */
    private Ingreso responder(Usuario usuario, SesionTerminal sesion, boolean navegador, String canal) {
        TerminalDeSesion terminal = sesion == null ? null : TerminalDeSesion.de(sesion);
        if (!navegador) {
            String token = sesion == null ? tokens.emitir(usuario) : tokens.emitir(usuario, sesion);
            return new Ingreso(TokenResponse.bearer(token, tokens.getDuracion().toSeconds(),
                    UsuarioResponse.de(usuario), terminal), null);
        }
        if (sesion != null && sesion.estaPendiente()) {
            return new Ingreso(TokenResponse.bearer(tokens.emitir(usuario, sesion, tokens.getDuracion(), true, canal),
                    tokens.getDuracion().toSeconds(), UsuarioResponse.de(usuario), terminal), null);
        }
        SesionesDeNavegador.CookieNueva renovacion = sesionesDeNavegador.abrir(usuario, sesion);
        return new Ingreso(TokenResponse.bearer(tokens.emitir(usuario, sesion, accesoNavegador, true, canal),
                accesoNavegador.toSeconds(), UsuarioResponse.de(usuario), terminal), renovacion);
    }

    Terminal terminalActiva(String credencial) {
        return terminales.porCredencial(credencial.trim())
                .orElseThrow(() -> new AccesoDenegadoException(
                        "Este equipo no es una terminal activa; pide al administrador que lo active"));
    }

    private static AccesoDenegadoException pinBloqueado() {
        return new AccesoDenegadoException("PIN bloqueado por " + BLOQUEO_DE_PIN.toMinutes()
                + " minutos tras varios intentos fallidos. Entra con tu usuario y contraseña o espera");
    }

    @Transactional(readOnly = true)
    public UsuarioResponse buscarPorUsername(String username) {
        return usuarios.findByUsername(username).map(UsuarioResponse::de)
                .orElseThrow(CredencialesInvalidasException::new);
    }
}
