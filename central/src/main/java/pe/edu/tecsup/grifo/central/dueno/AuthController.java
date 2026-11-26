package pe.edu.tecsup.grifo.central.dueno;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.central.comun.LlaveDeFirma;
import pe.edu.tecsup.grifo.central.comun.SeguridadConfig;

/** Ingreso del dueño. La respuesta tiene la misma forma que la del ingreso de una sede, para que la app no cambie. */
@RestController
public class AuthController {

    public record Credenciales(@NotBlank String username, @NotBlank String password) {
    }

    public record Usuario(Integer id, String username, String nombre, String rol, boolean activo) {
        static Usuario de(Dueno dueno) {
            return new Usuario(dueno.getId(), dueno.getUsername(), dueno.getNombre(), SeguridadConfig.DUENO, dueno.isActivo());
        }
    }

    /** tipo y expiraEnSegundos: los nombres que usa el ingreso de una sede, que es lo que la app ya lee. */
    public record SesionAbierta(String token, String tipo, long expiraEn, long expiraEnSegundos, Usuario usuario) {
    }

    public record CambioDeClave(@NotBlank String actual,
            @NotBlank @Size(min = DuenoInicial.LARGO_MINIMO, max = DuenoInicial.LARGO_MAXIMO, message = "debe tener entre 8 y 72 caracteres") String nueva) {
    }

    private final Ingreso ingreso;
    private final Tokens tokens;
    private final LlaveDeFirma llave;

    public AuthController(Ingreso ingreso, Tokens tokens, LlaveDeFirma llave) {
        this.ingreso = ingreso;
        this.tokens = tokens;
        this.llave = llave;
    }

    @PostMapping("/api/v1/auth/login")
    public SesionAbierta ingresar(@Valid @RequestBody Credenciales credenciales) {
        return abrir(ingreso.ingresar(credenciales.username(), credenciales.password()));
    }

    /** Un token todavía vigente se cambia por otro nuevo: la app lo hace sola antes de que venza. */
    @PostMapping("/api/v1/auth/renovar")
    public SesionAbierta renovar(@AuthenticationPrincipal Jwt token) {
        return abrir(ingreso.porUsername(token.getSubject()));
    }

    @GetMapping("/api/v1/auth/yo")
    public Usuario yo(@AuthenticationPrincipal Jwt token) {
        return Usuario.de(ingreso.porUsername(token.getSubject()));
    }

    @PostMapping("/api/v1/auth/clave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void cambiarClave(@AuthenticationPrincipal Jwt token, @Valid @RequestBody CambioDeClave cambio) {
        ingreso.cambiarClave(token.getSubject(), cambio.actual(), cambio.nueva());
    }

    /** La llave pública de firma (JWKS, RFC 7517): sirve para verificar tokens, no para crearlos. */
    @GetMapping("/api/v1/auth/jwks")
    public Map<String, Object> jwks() {
        return llave.publica().toJSONObject();
    }

    private SesionAbierta abrir(Dueno dueno) {
        return new SesionAbierta(tokens.emitir(dueno), "Bearer", tokens.segundos(), tokens.segundos(), Usuario.de(dueno));
    }
}
