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

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService servicio;

    public AuthController(AuthService servicio) {
        this.servicio = servicio;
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

    /** Cualquier usuario con sesión. Devuelve quién es según su token. */
    @GetMapping("/yo")
    public UsuarioResponse yo(@AuthenticationPrincipal Jwt token) {
        return servicio.buscarPorUsername(token.getSubject());
    }
}
