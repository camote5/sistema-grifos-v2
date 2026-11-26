package pe.edu.tecsup.grifo.auth;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;
import pe.edu.tecsup.grifo.comun.CanalDeAcceso;

/**
 * Cookies del navegador (docs/v2/backend.md 4.2): siempre HttpOnly y SameSite=Strict; Secure según
 * grifo.cookies.seguras (solo false en desarrollo sin HTTPS).
 */
@Component
public class CookiesDeSesion {

    public static final String RENOVACION = "grifo_renovacion";
    /** La del enlace de terminales: panel y terminal comparten dominio y no deben pisarse la sesión. */
    public static final String RENOVACION_TERMINAL = "grifo_renovacion_terminal";
    public static final String ACTIVACION = "grifo_activacion";
    public static final String TERMINAL = "grifo_terminal";
    /**
     * Sufijo opcional de los nombres (grifo.cookies.sufijo): dos celdas bajo el mismo nombre de host comparten cookies
     * en el navegador aunque usen puertos distintos, así que cada una lleva el suyo (docs/v2/backend.md 4.19).
     */
    private static final String SUFIJO = "${grifo.cookies.sufijo:}";
    /** Para {@code @CookieValue}: Spring resuelve el marcador con la configuración. */
    public static final String TERMINAL_EN_PETICION = TERMINAL + SUFIJO;
    public static final String ACTIVACION_EN_PETICION = ACTIVACION + SUFIJO;
    public static final String RUTA_ACTIVACION = "/api/v1/activacion";
    /** Chrome no guarda cookies por más de 400 días: se reemite en cada uso para que no venza. */
    public static final Duration VIDA_TERMINAL = Duration.ofDays(400);
    /** Solo viaja a las rutas de sesión, nunca al resto de la API. */
    public static final String RUTA_AUTH = "/api/v1/auth";

    private final boolean seguras;
    private final String sufijo;

    public CookiesDeSesion(@Value("${grifo.cookies.seguras}") boolean seguras,
            @Value("${grifo.cookies.sufijo:}") String sufijo) {
        this.seguras = seguras;
        // Sin recortar: @CookieValue lee el valor tal cual, y los dos nombres deben ser idénticos.
        this.sufijo = sufijo == null ? "" : sufijo;
        if (!this.sufijo.matches("[A-Za-z0-9_-]{0,20}")) {
            throw new IllegalStateException("GRIFO_COOKIES_SUFIJO solo admite letras, números, guion y guion bajo,"
                    + " sin espacios");
        }
    }

    /** El nombre con que esta instalación emite y lee la cookie: el de siempre más su sufijo. */
    public String nombre(String base) {
        return base + sufijo;
    }

    /** El nombre de la cookie de renovación del canal: terminal tiene la suya; admin o sin canal, la de siempre. */
    public static String nombreDeRenovacion(String canal) {
        return CanalDeAcceso.TERMINAL.equals(canal) ? RENOVACION_TERMINAL : RENOVACION;
    }

    /** La cookie de renovación del canal con su valor; maxAge es lo que le queda a su familia. */
    public ResponseCookie renovacion(String canal, String valor, Duration maxAge) {
        return armar(nombreDeRenovacion(canal), valor, RUTA_AUTH, maxAge);
    }

    /** Borra la cookie de renovación del canal (al salir). */
    public ResponseCookie borrarRenovacion(String canal) {
        return borrar(nombreDeRenovacion(canal), RUTA_AUTH);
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
        return ResponseCookie.from(nombre(nombre), valor).path(ruta).maxAge(maxAge).httpOnly(true).secure(seguras)
                .sameSite("Strict").build();
    }

    /** La misma cookie vacía y con Max-Age=0: el navegador la descarta. */
    public ResponseCookie borrar(String nombre, String ruta) {
        return armar(nombre, "", ruta, Duration.ZERO);
    }
}
