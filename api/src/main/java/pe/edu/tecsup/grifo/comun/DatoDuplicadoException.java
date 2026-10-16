package pe.edu.tecsup.grifo.comun;

/** Ya existe un registro con un dato que debe ser único (por ejemplo, un código). Se responde con 409. */
public class DatoDuplicadoException extends RuntimeException {

    public DatoDuplicadoException(String mensaje) {
        super(mensaje);
    }
}
