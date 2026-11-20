package pe.edu.tecsup.grifo.auth;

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
import pe.edu.tecsup.grifo.auth.dto.LoginPinRequest;
import pe.edu.tecsup.grifo.auth.dto.LoginRequest;
import pe.edu.tecsup.grifo.auth.dto.OperadorDeTerminal;
import pe.edu.tecsup.grifo.auth.dto.RegistroRequest;
import pe.edu.tecsup.grifo.auth.dto.TokenResponse;
import pe.edu.tecsup.grifo.auth.dto.UsuarioResponse;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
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
    static final String CLIENTE = "X-Grifo-Cliente";

    private final AuthService servicio;
    private final TerminalService terminales;
    private final UsuarioService usuarios;
    private final CookiesDeSesion cookies;

    public AuthController(AuthService servicio, TerminalService terminales, UsuarioService usuarios,
            CookiesDeSesion cookies) {
        this.servicio = servicio;
        this.terminales = terminales;
        this.usuarios = usuarios;
        this.cookies = cookies;
    }

    /** Público. Devuelve el token que el cliente usará en las demás peticiones. */
    @PostMapping("/login")
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest solicitud,
            @RequestHeader(name = CLIENTE, required = false) String cliente) {
        return responder(servicio.iniciarSesion(solicitud, esNavegador(cliente)));
    }

    /**
     * Público, pero exige la credencial de una terminal activa. Devuelve los operadores con PIN
     * para que cada uno toque su nombre en la pantalla de ingreso.
     */
    @PostMapping("/terminal/operadores")
    public List<OperadorDeTerminal> operadoresDeTerminal(@Valid @RequestBody CredencialDeTerminal solicitud) {
        return servicio.operadoresDeTerminal(solicitud.terminal());
    }

    /** Público. Ingreso del operador con su PIN desde una terminal activada. */
    @PostMapping("/login-pin")
    public ResponseEntity<TokenResponse> loginConPin(@Valid @RequestBody LoginPinRequest solicitud,
            @RequestHeader(name = CLIENTE, required = false) String cliente) {
        return responder(servicio.iniciarSesionConPin(solicitud, esNavegador(cliente)));
    }

    /**
     * Cambia el token de un ingreso pendiente por uno de trabajo, una vez aprobado (4.2). Si fue
     * rechazado responde 403 con el motivo; si aún espera, 422. Con la cabecera del navegador, entrega
     * además la cookie de renovación (una vez); un token del navegador ya de trabajo responde 403.
     */
    @PostMapping("/renovar")
    public ResponseEntity<TokenResponse> renovar(@AuthenticationPrincipal Jwt token,
            @RequestHeader(name = CLIENTE, required = false) String cliente) {
        return responder(servicio.renovar(Sesion.de(token), esNavegador(cliente),
                Boolean.TRUE.equals(token.getClaimAsBoolean(Sesion.CLAIM_NAVEGADOR)),
                Boolean.TRUE.equals(token.getClaimAsBoolean(Sesion.CLAIM_PENDIENTE))));
    }

    /**
     * Público para Spring Security: la cookie reemplaza al token. Exige la cabecera del navegador (403
     * sin ella: otro sitio no puede ponerla) y una cookie vigente (401). Responde un acceso nuevo y la
     * cookie siguiente; una cookie ya usada revoca toda su familia.
     */
    @PostMapping("/renovar-sesion")
    public ResponseEntity<TokenResponse> renovarSesion(
            @CookieValue(name = CookiesDeSesion.RENOVACION, required = false) String cookie,
            @RequestHeader(name = CLIENTE, required = false) String cliente) {
        if (!esNavegador(cliente)) {
            throw new AccesoDenegadoException("La sesión se renueva solo desde el navegador");
        }
        return responder(servicio.renovarSesion(cookie));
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
     * ya no sirve para vender. El cliente descarta el token. Si llega la cookie de renovación, revoca su
     * familia; responde siempre con la cookie borrada (Max-Age=0), llegue o no.
     */
    @PostMapping("/salir")
    public ResponseEntity<Void> salir(@AuthenticationPrincipal Jwt token,
            @CookieValue(name = CookiesDeSesion.RENOVACION, required = false) String cookie) {
        servicio.salir(Sesion.de(token), cookie);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookies.borrarRenovacion().toString())
                .build();
    }

    /** Cualquier usuario con sesión. Devuelve quién es según su token. */
    @GetMapping("/yo")
    public UsuarioResponse yo(@AuthenticationPrincipal Jwt token) {
        return servicio.buscarPorUsername(token.getSubject());
    }

    private ResponseEntity<TokenResponse> responder(AuthService.Ingreso ingreso) {
        ResponseEntity.BodyBuilder respuesta = ResponseEntity.ok();
        if (ingreso.renovacion() != null) {
            // Max-Age: lo que le queda a la familia, que no se alarga al renovar.
            Duration resta = Duration.between(Fechas.ahora(), ingreso.renovacion().venceEn());
            respuesta.header(HttpHeaders.SET_COOKIE, cookies.renovacion(ingreso.renovacion().valor(),
                    resta.isNegative() ? Duration.ZERO : resta).toString());
        }
        return respuesta.body(ingreso.respuesta());
    }

    private static boolean esNavegador(String cliente) {
        return "navegador".equals(cliente);
    }
}
