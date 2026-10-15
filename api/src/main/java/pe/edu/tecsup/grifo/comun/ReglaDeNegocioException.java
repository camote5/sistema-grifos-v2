package pe.edu.tecsup.grifo.comun;

/**
 * Los datos son válidos, pero la operación viola una regla del negocio (por ejemplo, conectar
 * una manguera a un tanque inactivo). Se responde con 422.
 */
public class ReglaDeNegocioException extends RuntimeException {

    public ReglaDeNegocioException(String mensaje) {
        super(mensaje);
    }
}
