package pe.edu.tecsup.grifo.precios.comun;

/** Los datos son válidos, pero la operación viola una regla del negocio. Se responde 422. */
public class ReglaDeNegocioException extends RuntimeException {

    public ReglaDeNegocioException(String mensaje) {
        super(mensaje);
    }
}
