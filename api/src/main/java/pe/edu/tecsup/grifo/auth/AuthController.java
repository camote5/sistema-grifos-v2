package pe.edu.tecsup.grifo.auth;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.auth.dto.LoginRequest;
import pe.edu.tecsup.grifo.auth.dto.RegistroRequest;
import pe.edu.tecsup.grifo.auth.dto.TokenResponse;
import pe.edu.tecsup.grifo.auth.dto.UsuarioResponse;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.terminal.TerminalService;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService servicio;
    private final TerminalService terminales;

    public AuthController(AuthService servicio, TerminalService terminales) {
        this.servicio = servicio;
        this.terminales = terminales;
    }

    /** Público. Devuelve el token que el cliente usará en las demás peticiones. */
    @PostMapping("/login")
    public TokenResponse login(@Valid @RequestBody LoginRequest solicitud) {
        return servicio.iniciarSesion(solicitud);
    }

    /** Solo ADMIN. Crea un usuario con su rol. */
    @PostMapping("/registro")
    @ResponseStatus(HttpStatus.CREATED)
    public UsuarioResponse registrar(@Valid @RequestBody RegistroRequest solicitud) {
        return servicio.registrar(solicitud);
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
