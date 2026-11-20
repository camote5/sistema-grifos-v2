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
    /** Solo viaja a las rutas de sesión, nunca al resto de la API. */
    public static final String RUTA_AUTH = "/api/v1/auth";

    private final boolean seguras;
    private final Duration duracionRenovacion;

    public CookiesDeSesion(@Value("${grifo.cookies.seguras}") boolean seguras,
            @Value("${grifo.sesion.renovacion}") Duration duracionRenovacion) {
        this.seguras = seguras;
        this.duracionRenovacion = duracionRenovacion;
    }

    /** La cookie de renovación con su valor; el servidor rechaza igual la que pasó su vencimiento. */
    public ResponseCookie renovacion(String valor) {
        return armar(RENOVACION, valor, RUTA_AUTH, duracionRenovacion);
    }

    /** Borra la cookie de renovación (al salir). */
    public ResponseCookie borrarRenovacion() {
        return borrar(RENOVACION, RUTA_AUTH);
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
