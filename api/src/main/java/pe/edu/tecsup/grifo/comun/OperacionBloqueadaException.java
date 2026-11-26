package pe.edu.tecsup.grifo.comun;

/** La operación no se puede hacer porque otro servicio es el dueño del dato (por ejemplo, los precios). Se responde 409. */
public class OperacionBloqueadaException extends RuntimeException {

    public OperacionBloqueadaException(String mensaje) {
        super(mensaje);
    }
}
