package pe.edu.tecsup.grifo.facturacion;

/**
 * El cliente tal como figura en el comprobante. Sin documento: tipo NINGUNO y el resto vacío.
 * verificacion: VERIFICADO, PENDIENTE (el proveedor no respondía) o null si no se verifica.
 */
public record DatosCliente(DocumentoCliente tipo, String numero, String nombre, String direccion,
        String verificacion) {

    public static final DatosCliente SIN_DOCUMENTO = new DatosCliente(DocumentoCliente.NINGUNO, null, null, null);

    public DatosCliente(DocumentoCliente tipo, String numero, String nombre, String direccion) {
        this(tipo, numero, nombre, direccion, null);
    }
}
