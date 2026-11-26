package pe.edu.tecsup.grifo.central.comun;

/** Ya existe un registro con ese dato único (409). */
public class DatoDuplicadoException extends RuntimeException {

    public DatoDuplicadoException(String mensaje) {
        super(mensaje);
    }
}
