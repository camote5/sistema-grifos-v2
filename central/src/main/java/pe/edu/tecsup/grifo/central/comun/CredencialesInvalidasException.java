package pe.edu.tecsup.grifo.central.comun;

/** Usuario o contraseña incorrectos (401). */
public class CredencialesInvalidasException extends RuntimeException {

    public CredencialesInvalidasException(String mensaje) {
        super(mensaje);
    }
}
