package pe.edu.tecsup.grifo.auth;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import java.time.Duration;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.auth.dto.CredencialDeTerminal;
import pe.edu.tecsup.grifo.auth.dto.EquipoDeTerminal;
import pe.edu.tecsup.grifo.auth.dto.LoginPinRequest;
import pe.edu.tecsup.grifo.auth.dto.LoginRequest;
import pe.edu.tecsup.grifo.auth.dto.OperadorDeTerminal;
import pe.edu.tecsup.grifo.auth.dto.RegistroRequest;
import pe.edu.tecsup.grifo.auth.dto.TokenResponse;
import pe.edu.tecsup.grifo.auth.dto.UsuarioResponse;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.comun.CampoObligatorioException;
import pe.edu.tecsup.grifo.comun.CanalDeAcceso;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.usuario.UsuarioService;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.CambioDeClaveRequest;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.UsuarioDetalle;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.UsuarioRequest;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    /** Cabecera con la que el React se identifica: con "navegador", acceso corto y cookie de renovación (V26). */
    public static final String CLIENTE = "X-Grifo-Cliente";

    private final AuthService servicio;
    private final TerminalService terminales;
    private final UsuarioService usuarios;
    private final CookiesDeSesion cookies;
    private final EquiposDeTerminal equipos;

    public AuthController(AuthService servicio, TerminalService terminales, UsuarioService usuarios,
            CookiesDeSesion cookies, EquiposDeTerminal equipos) {
        this.equipos = equipos;
        this.servicio = servicio;
        this.terminales = terminales;
        this.usuarios = usuarios;
        this.cookies = cookies;
    }

    /** Público. Devuelve el token que el cliente usará en las demás peticiones. */
    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest solicitud,
            @RequestHeader(name = CLIENTE, required = false) String cliente,
            @CookieValue(name = CookiesDeSesion.TERMINAL_EN_PETICION, required = false) String credencial,
            HttpServletRequest peticion) {
        // Solo la pantalla de la terminal (desdeTerminal) usa la cookie; un ingreso del panel la ignora.
        boolean deLaCookie = esNavegador(cliente) && Boolean.TRUE.equals(solicitud.desdeTerminal())
                && (solicitud.terminal() == null || solicitud.terminal().isBlank())
                && credencial != null && !credencial.isBlank();
        if (esNavegador(cliente) && Boolean.TRUE.equals(solicitud.desdeTerminal())) {
            CampoObligatorioException.exigir(deLaCookie ? credencial : solicitud.terminal(), "terminal",
                    "La credencial de la terminal es obligatoria");
        }
        LoginRequest efectiva = deLaCookie ? new LoginRequest(solicitud.username(), solicitud.password(),
                credencial, solicitud.desdeTerminal()) : solicitud;
        String canal = CanalDeAcceso.de(peticion);
        return responder(servicio.iniciarSesion(efectiva, esNavegador(cliente), canal),
                deLaCookie ? credencial : null, canal);
    }

    /**
     * Público, pero exige la credencial de una terminal activa. Devuelve los operadores con PIN
     * para que cada uno toque su nombre en la pantalla de ingreso.
     */
    @PostMapping("/terminal/operadores")
    public ResponseEntity<List<OperadorDeTerminal>> operadoresDeTerminal(
            @Valid @RequestBody(required = false) CredencialDeTerminal solicitud,
            @RequestHeader(name = CLIENTE, required = false) String cliente,
            @CookieValue(name = CookiesDeSesion.TERMINAL_EN_PETICION, required = false) String cookie) {
        String credencial = credencialDe(solicitud == null ? null : solicitud.terminal(), cliente, cookie);
        List<OperadorDeTerminal> operadores = servicio.operadoresDeTerminal(credencial);
        return conCookieDeTerminal(ResponseEntity.ok(), cliente, cookie, credencial).body(operadores);
    }

    /**
     * Público, con la misma credencial y los mismos errores que /terminal/operadores. Describe el equipo (código,
     * isla, estación, mangueras y turno del momento) para la pantalla de ingreso; también sirve a la terminal
     * para saber si ya está activada.
     */
    @PostMapping("/terminal/equipo")
    public ResponseEntity<EquipoDeTerminal> equipoDeTerminal(
            @Valid @RequestBody(required = false) CredencialDeTerminal solicitud,
            @RequestHeader(name = CLIENTE, required = false) String cliente,
            @CookieValue(name = CookiesDeSesion.TERMINAL_EN_PETICION, required = false) String cookie) {
        String credencial = credencialDe(solicitud == null ? null : solicitud.terminal(), cliente, cookie);
        EquipoDeTerminal equipo = equipos.de(credencial);
        return conCookieDeTerminal(ResponseEntity.ok(), cliente, cookie, credencial).body(equipo);
    }

    /** Público. Ingreso del operador con su PIN desde una terminal activada. */
    @PostMapping("/login-pin")
    public ResponseEntity<TokenResponse> loginConPin(@Valid @RequestBody LoginPinRequest solicitud,
            @RequestHeader(name = CLIENTE, required = false) String cliente,
            @CookieValue(name = CookiesDeSesion.TERMINAL_EN_PETICION, required = false) String cookie,
            HttpServletRequest peticion) {
        String credencial = credencialDe(solicitud.terminal(), cliente, cookie);
        LoginPinRequest efectiva = new LoginPinRequest(credencial, solicitud.usuarioId(), solicitud.pin());
        String canal = CanalDeAcceso.de(peticion);
        return responder(servicio.iniciarSesionConPin(efectiva, esNavegador(cliente), canal),
                esNavegador(cliente) && cookie != null && cookie.equals(credencial) ? credencial : null, canal);
    }

    /**
     * Cambia el token de un ingreso pendiente por uno de trabajo, una vez aprobado (4.2). Si fue
     * rechazado responde 403 con el motivo; si aún espera, 422. Con la cabecera del navegador, entrega
     * además la cookie de renovación (una vez); un token del navegador ya de trabajo responde 403.
     */
    @PostMapping("/renovar")
    public ResponseEntity<TokenResponse> renovar(@AuthenticationPrincipal Jwt token,
            @RequestHeader(name = CLIENTE, required = false) String cliente, HttpServletRequest peticion) {
        String canal = esNavegador(cliente) ? CanalDeAcceso.de(peticion) : null;
        return responder(servicio.renovar(Sesion.de(token), esNavegador(cliente),
                Boolean.TRUE.equals(token.getClaimAsBoolean(Sesion.CLAIM_NAVEGADOR)),
                Boolean.TRUE.equals(token.getClaimAsBoolean(Sesion.CLAIM_PENDIENTE)), canal), null, canal);
    }

    /**
     * Público para Spring Security: la cookie reemplaza al token. Exige la cabecera del navegador (403
     * sin ella: otro sitio no puede ponerla) y una cookie vigente (401). Responde un acceso nuevo y la
     * cookie siguiente; una cookie ya usada revoca toda su familia.
     */
    @Operation(parameters = {
            @Parameter(in = ParameterIn.COOKIE, name = CookiesDeSesion.RENOVACION, required = false,
                    description = "Cookie de renovación del panel (canal admin o sin canal)"),
            @Parameter(in = ParameterIn.COOKIE, name = CookiesDeSesion.RENOVACION_TERMINAL, required = false,
                    description = "Cookie de renovación de la terminal (canal terminal)")})
    @PostMapping("/renovar-sesion")
    public ResponseEntity<TokenResponse> renovarSesion(
            @RequestHeader(name = CLIENTE, required = false) String cliente, HttpServletRequest peticion) {
        if (!esNavegador(cliente)) {
            throw new AccesoDenegadoException("La sesión se renueva solo desde el navegador");
        }
        String canal = CanalDeAcceso.de(peticion);
        return responder(servicio.renovarSesion(cookieDeRenovacion(peticion, canal), canal), null, canal);
    }

    /** Solo ADMIN. Crea un usuario con su rol; es lo mismo que POST /api/v1/usuarios. */
    @PostMapping("/registro")
    @ResponseStatus(HttpStatus.CREATED)
    public UsuarioDetalle registrar(@Valid @RequestBody RegistroRequest solicitud) {
        return usuarios.crear(new UsuarioRequest(solicitud.username(), solicitud.email(), solicitud.password(),
                solicitud.rol(), solicitud.trabajadorId()));
    }

    /** Cualquier usuario con sesión cambia su propia contraseña. */
    @PostMapping("/clave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cambiarClave(@Valid @RequestBody CambioDeClaveRequest solicitud, @AuthenticationPrincipal Jwt token) {
        usuarios.cambiarMiClave(Sesion.de(token), solicitud.actual(), solicitud.nueva());
    }

    /**
     * Cierra la sesión de terminal del token (v2): queda registrada la hora de salida y el token
     * ya no sirve para vender. El cliente descarta el token. Si llega la cookie de renovación de su canal,
     * revoca su familia; responde siempre con esa cookie borrada (Max-Age=0), llegue o no. La del otro canal
     * no se toca.
     */
    @Operation(parameters = {
            @Parameter(in = ParameterIn.COOKIE, name = CookiesDeSesion.RENOVACION, required = false,
                    description = "Cookie de renovación del panel (canal admin o sin canal)"),
            @Parameter(in = ParameterIn.COOKIE, name = CookiesDeSesion.RENOVACION_TERMINAL, required = false,
                    description = "Cookie de renovación de la terminal (canal terminal)")})
    @PostMapping("/salir")
    public ResponseEntity<Void> salir(@AuthenticationPrincipal Jwt token, HttpServletRequest peticion) {
        String canal = CanalDeAcceso.de(peticion);
        servicio.salir(Sesion.de(token), cookieDeRenovacion(peticion, canal));
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookies.borrarRenovacion(canal).toString()).build();
    }

    /** Cualquier usuario con sesión. Devuelve quién es según su token. */
    @GetMapping("/yo")
    public UsuarioResponse yo(@AuthenticationPrincipal Jwt token) {
        return servicio.buscarPorUsername(token.getSubject());
    }

    /**
     * La credencial de la terminal: la del cuerpo; si falta y viene la cabecera del navegador, la de la
     * cookie grifo_terminal. Sin ninguna, 400 con el mensaje de siempre.
     */
    private static String credencialDe(String delCuerpo, String cliente, String cookie) {
        String credencial = delCuerpo != null && !delCuerpo.isBlank() ? delCuerpo : esNavegador(cliente) ? cookie : null;
        return CampoObligatorioException.exigir(credencial, "terminal", "La credencial de la terminal es obligatoria");
    }

    /** Reemite la cookie de la terminal (Max-Age nuevo) si la credencial salió de ella. */
    private ResponseEntity.BodyBuilder conCookieDeTerminal(ResponseEntity.BodyBuilder respuesta, String cliente,
            String cookie, String credencial) {
        if (esNavegador(cliente) && cookie != null && cookie.equals(credencial)) {
            respuesta.header(HttpHeaders.SET_COOKIE, cookies.terminal(credencial).toString());
        }
        return respuesta;
    }

    /** La cookie de renovación del canal de la petición (la del panel si no hay canal). */
    private String cookieDeRenovacion(HttpServletRequest peticion, String canal) {
        if (peticion.getCookies() == null) {
            return null;
        }
        String nombre = cookies.nombre(CookiesDeSesion.nombreDeRenovacion(canal));
        for (jakarta.servlet.http.Cookie cookie : peticion.getCookies()) {
            if (nombre.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    /** credencialDeCookie: si el ingreso usó la cookie de la terminal, se reemite con su plazo completo. */
    private ResponseEntity<TokenResponse> responder(AuthService.Ingreso ingreso, String credencialDeCookie,
            String canal) {
        ResponseEntity.BodyBuilder respuesta = ResponseEntity.ok();
        if (credencialDeCookie != null) {
            respuesta.header(HttpHeaders.SET_COOKIE, cookies.terminal(credencialDeCookie).toString());
        }
        if (ingreso.renovacion() != null) {
            // Max-Age: lo que le queda a la familia, que no se alarga al renovar.
            Duration resta = Duration.between(Fechas.ahora(), ingreso.renovacion().venceEn());
            respuesta.header(HttpHeaders.SET_COOKIE, cookies.renovacion(canal, ingreso.renovacion().valor(),
                    resta.isNegative() ? Duration.ZERO : resta).toString());
        }
        return respuesta.body(ingreso.respuesta());
    }

    private static boolean esNavegador(String cliente) {
        return "navegador".equals(cliente);
    }
}
