package pe.edu.tecsup.grifo.auth;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

/**
 * Cookies del navegador (docs/v2/backend.md 4.2): siempre HttpOnly y SameSite=Strict; Secure según
 * grifo.cookies.seguras (solo false en desarrollo sin HTTPS).
 */
@Component
public class CookiesDeSesion {

    public static final String RENOVACION = "grifo_renovacion";
    public static final String ACTIVACION = "grifo_activacion";
    public static final String TERMINAL = "grifo_terminal";
    public static final String RUTA_ACTIVACION = "/api/v1/activacion";
    /** Chrome no guarda cookies por más de 400 días: se reemite en cada uso para que no venza. */
    public static final Duration VIDA_TERMINAL = Duration.ofDays(400);
    /** Solo viaja a las rutas de sesión, nunca al resto de la API. */
    public static final String RUTA_AUTH = "/api/v1/auth";

    private final boolean seguras;

    public CookiesDeSesion(@Value("${grifo.cookies.seguras}") boolean seguras) {
        this.seguras = seguras;
    }

    /** La cookie de renovación con su valor; maxAge es lo que le queda a su familia. */
    public ResponseCookie renovacion(String valor, Duration maxAge) {
        return armar(RENOVACION, valor, RUTA_AUTH, maxAge);
    }

    /** Borra la cookie de renovación (al salir). */
    public ResponseCookie borrarRenovacion() {
        return borrar(RENOVACION, RUTA_AUTH);
    }

    /** El secreto de la solicitud de activación; vence con ella (maxAge = lo que le queda). */
    public ResponseCookie activacion(String secreto, Duration maxAge) {
        return armar(ACTIVACION, secreto, RUTA_ACTIVACION, maxAge);
    }

    public ResponseCookie borrarActivacion() {
        return borrar(ACTIVACION, RUTA_ACTIVACION);
    }

    /** La credencial del equipo: vive hasta que se desvincula (400 días, renovados en cada uso). */
    public ResponseCookie terminal(String credencial) {
        return armar(TERMINAL, credencial, RUTA_AUTH, VIDA_TERMINAL);
    }

    public ResponseCookie armar(String nombre, String valor, String ruta, Duration maxAge) {
        return ResponseCookie.from(nombre, valor).path(ruta).maxAge(maxAge).httpOnly(true).secure(seguras)
                .sameSite("Strict").build();
    }

    /** La misma cookie vacía y con Max-Age=0: el navegador la descarta. */
    public ResponseCookie borrar(String nombre, String ruta) {
        return armar(nombre, "", ruta, Duration.ZERO);
    }
}
