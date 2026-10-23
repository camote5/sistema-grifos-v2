package pe.edu.tecsup.grifo.documento;

/**
 * El proveedor que consulta DNI en RENIEC y RUC en SUNAT. La API no depende de un proveedor:
 * cada uno es un adaptador de esta interfaz, elegido con grifo.documentos.proveedor.
 *
 * Un adaptador no lanza excepciones por fallas de red o del proveedor: responde ERROR_TEMPORAL y
 * la verificación sigue con lo que ya tenga guardado.
 */
public interface ConsultaDocumento {

    /** Nombre guardado como fuente de cada verificación: DECOLECTA, SIMULADO. */
    String fuente();

    Respuesta consultarDni(String dni);

    Respuesta consultarRuc(String ruc);

    enum Resultado {
        ENCONTRADO, NO_EXISTE, ERROR_TEMPORAL
    }

    /** nombre: el nombre completo o la razón social. estado y condicion solo vienen en un RUC. */
    record Respuesta(Resultado resultado, String nombre, String direccion, String estado, String condicion,
            String mensaje) {

        public static Respuesta dni(String nombre) {
            return new Respuesta(Resultado.ENCONTRADO, nombre, null, null, null, null);
        }

        public static Respuesta ruc(String razonSocial, String direccion, String estado, String condicion) {
            return new Respuesta(Resultado.ENCONTRADO, razonSocial, direccion, estado, condicion, null);
        }

        public static Respuesta noExiste() {
            return new Respuesta(Resultado.NO_EXISTE, null, null, null, null, null);
        }

        public static Respuesta errorTemporal(String mensaje) {
            return new Respuesta(Resultado.ERROR_TEMPORAL, null, null, null, null, mensaje);
        }
    }
}
