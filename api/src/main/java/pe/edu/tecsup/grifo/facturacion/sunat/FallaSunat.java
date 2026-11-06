package pe.edu.tecsup.grifo.facturacion.sunat;

/**
 * SUNAT respondió con un SOAP Fault. El código son los dígitos del faultcode
 * (soap-env:Client.2017 → "2017"); vacío si no trae.
 */
class FallaSunat extends Exception {

    private final String codigo;

    FallaSunat(String faultcode, String faultstring) {
        super(faultstring);
        String ultimo = faultcode == null ? "" : faultcode.substring(faultcode.lastIndexOf('.') + 1);
        this.codigo = ultimo.matches("\\d+") ? ultimo : "";
    }

    String codigo() {
        return codigo;
    }
}
