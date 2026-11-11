package pe.edu.tecsup.grifo.auth;

/** El nombre de usuario está bloqueado por varias contraseñas incorrectas seguidas (V23). Responde 429. */
public class DemasiadosIntentosException extends RuntimeException {

    public DemasiadosIntentosException(long minutos) {
        super("Demasiados intentos fallidos. Vuelve a intentar en " + minutos + (minutos == 1 ? " minuto" : " minutos"));
    }
}
