package pe.edu.tecsup.grifo.central.comun;

/** No existe lo que se pidió (sede, combustible, cálculo). Se responde 404. */
public class RecursoNoEncontradoException extends RuntimeException {

    public RecursoNoEncontradoException(String mensaje) {
        super(mensaje);
    }
}
