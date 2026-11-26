package pe.edu.tecsup.grifo.precios.lista;

/** El PDF no tiene el formato esperado: no se calcula nada con él. */
public class ListaIlegibleException extends RuntimeException {

    public ListaIlegibleException(String mensaje) {
        super(mensaje);
    }

    public ListaIlegibleException(String mensaje, Throwable causa) {
        super(mensaje, causa);
    }
}
