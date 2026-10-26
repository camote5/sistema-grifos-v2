package pe.edu.tecsup.grifo.auth;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.usuario.UsuarioService;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.CambioDeClaveRequest;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.UsuarioDetalle;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.UsuarioRequest;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService servicio;
    private final TerminalService terminales;
    private final UsuarioService usuarios;

    public AuthController(AuthService servicio, TerminalService terminales, UsuarioService usuarios) {
        this.servicio = servicio;
        this.terminales = terminales;
        this.usuarios = usuarios;
    }

    /** Público. Devuelve el token que el cliente usará en las demás peticiones. */
    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest solicitud) {
        return servicio.iniciarSesion(solicitud);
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
    public TokenResponse loginConPin(@Valid @RequestBody LoginPinRequest solicitud) {
        return servicio.iniciarSesionConPin(solicitud);
    }

    /**
     * Cambia el token de un ingreso pendiente por uno de trabajo, una vez aprobado (4.2). Si fue
     * rechazado responde 403 con el motivo; si aún espera, 422.
     */
    @PostMapping("/renovar")
    public TokenResponse renovar(@AuthenticationPrincipal Jwt token) {
        return servicio.renovar(Sesion.de(token));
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
     * ya no sirve para vender. El cliente descarta el token.
     */
    @PostMapping("/salir")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void salir(@AuthenticationPrincipal Jwt token) {
        Sesion sesion = Sesion.de(token);
        if (sesion.enTerminal()) {
            terminales.cerrarSesion(sesion.sesionId(), sesion.usuarioId());
        }
    }

    /** Cualquier usuario con sesión. Devuelve quién es según su token. */
    @GetMapping("/yo")
    public UsuarioResponse yo(@AuthenticationPrincipal Jwt token) {
        return servicio.buscarPorUsername(token.getSubject());
    }
}
