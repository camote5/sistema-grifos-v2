package pe.edu.tecsup.grifo.comun;

/**
 * El usuario está identificado, pero no puede hacer esto desde aquí (por ejemplo, un operador que
 * entra sin una terminal registrada). Se responde con 403.
 */
public class AccesoDenegadoException extends RuntimeException {

    public AccesoDenegadoException(String mensaje) {
        super(mensaje);
    }
}
