package pe.edu.tecsup.grifo.auth;

/**
 * Usuario inexistente, contraseña incorrecta o usuario inactivo. A propósito es un solo
 * error: distinguirlos le diría a un atacante qué usuarios existen.
 */
public class CredencialesInvalidasException extends RuntimeException {

    public CredencialesInvalidasException() {
        super("Usuario o contraseña incorrectos");
    }

    public CredencialesInvalidasException(String mensaje) {
        super(mensaje);
    }
}
