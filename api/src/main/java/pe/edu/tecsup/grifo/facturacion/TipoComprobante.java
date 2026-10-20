package pe.edu.tecsup.grifo.facturacion;

/** Tipos de comprobante del catálogo 01 de SUNAT que emite el grifo. */
public enum TipoComprobante {

    FACTURA("01", 'F'),
    BOLETA("03", 'B'),
    NOTA_CREDITO("07", ' ');

    private final String codigo;
    private final char letraSerie;

    TipoComprobante(String codigo, char letraSerie) {
        this.codigo = codigo;
        this.letraSerie = letraSerie;
    }

    public String codigo() {
        return codigo;
    }

    /** Primera letra de la serie: F para facturas y sus notas, B para boletas y sus notas. */
    public char letraSerie() {
        return letraSerie;
    }

    public static TipoComprobante deCodigo(String codigo) {
        for (TipoComprobante tipo : values()) {
            if (tipo.codigo.equals(codigo)) {
                return tipo;
            }
        }
        throw new IllegalArgumentException("Tipo de comprobante desconocido: " + codigo);
    }
}
