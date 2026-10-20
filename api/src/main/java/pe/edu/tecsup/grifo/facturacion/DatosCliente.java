package pe.edu.tecsup.grifo.facturacion;

/** El cliente tal como figura en el comprobante. Sin documento: tipo NINGUNO y el resto vacío. */
public record DatosCliente(DocumentoCliente tipo, String numero, String nombre, String direccion) {

    public static final DatosCliente SIN_DOCUMENTO = new DatosCliente(DocumentoCliente.NINGUNO, null, null, null);
}
