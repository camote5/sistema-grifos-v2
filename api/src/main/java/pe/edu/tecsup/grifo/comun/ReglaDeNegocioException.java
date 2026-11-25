package pe.edu.tecsup.grifo.comun;

/**
 * Los datos son válidos, pero la operación viola una regla del negocio (por ejemplo, conectar
 * una manguera a un tanque inactivo). Se responde con 422.
 */
public class ReglaDeNegocioException extends RuntimeException {

    private final String codigo;

    public ReglaDeNegocioException(String mensaje) {
        this(mensaje, null);
    }

    /** codigo: identificador estable de la regla (p. ej. PAGOS_NO_SUMAN) para quien no debe depender del texto. */
    public ReglaDeNegocioException(String mensaje, String codigo) {
        super(mensaje);
        this.codigo = codigo;
    }

    public String getCodigo() {
        return codigo;
    }
}
