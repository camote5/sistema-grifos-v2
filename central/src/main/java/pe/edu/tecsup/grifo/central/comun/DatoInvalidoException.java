package pe.edu.tecsup.grifo.central.comun;

/** Un dato de la petición no es válido (un filtro desconocido, por ejemplo). Se responde 400. */
public class DatoInvalidoException extends RuntimeException {

    public DatoInvalidoException(String mensaje) {
        super(mensaje);
    }
}
