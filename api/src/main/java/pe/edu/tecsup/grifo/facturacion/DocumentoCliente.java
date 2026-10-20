package pe.edu.tecsup.grifo.facturacion;

import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Ruc;

/**
 * Tipo de documento del cliente, con su código del catálogo 06 de SUNAT y la regla de formato de
 * su número.
 */
public enum DocumentoCliente {

    NINGUNO("-"),
    DNI("1"),
    CE("4"),
    RUC("6"),
    PASAPORTE("7");

    private final String codigoSunat;

    DocumentoCliente(String codigoSunat) {
        this.codigoSunat = codigoSunat;
    }

    public String codigoSunat() {
        return codigoSunat;
    }

    public static DocumentoCliente deCodigoSunat(String codigo) {
        for (DocumentoCliente tipo : values()) {
            if (tipo.codigoSunat.equals(codigo)) {
                return tipo;
            }
        }
        throw new IllegalArgumentException("Tipo de documento desconocido: " + codigo);
    }

    /** Valida el número según el tipo; falla con un mensaje para el operador. */
    public void validar(String numero) {
        boolean valido = switch (this) {
            case NINGUNO -> true;
            case DNI -> numero != null && numero.matches("^\\d{8}$");
            case RUC -> Ruc.esValido(numero);
            case CE, PASAPORTE -> numero != null && numero.matches("^[A-Za-z0-9]{6,12}$");
        };
        if (!valido) {
            throw new ReglaDeNegocioException("El número de " + name() + " del cliente no es válido");
        }
    }
}
