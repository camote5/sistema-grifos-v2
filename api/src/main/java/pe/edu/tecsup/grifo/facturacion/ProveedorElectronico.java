package pe.edu.tecsup.grifo.facturacion;

/**
 * El PSE u OSE que firma y envía los comprobantes a SUNAT. La API no depende de un proveedor:
 * cada uno es un adaptador de esta interfaz, elegido con grifo.facturacion.proveedor.
 *
 * Un adaptador no lanza excepciones por fallas de red o del proveedor: responde ERROR_TEMPORAL y
 * el emisor reintenta más tarde. NO_EXISTE solo lo devuelve consultar.
 */
public interface ProveedorElectronico {

    Respuesta enviar(DocumentoElectronico documento);

    /** Estado de un comprobante ya enviado; sirve para no reenviar uno que sí llegó. */
    Respuesta consultar(String tipo, String serie, int numero);

    enum Resultado {
        ACEPTADO, OBSERVADO, RECHAZADO, NO_EXISTE, ERROR_TEMPORAL
    }

    record Respuesta(Resultado resultado, String codigo, String mensaje, String hash, String qr, String enlacePdf,
            String enlaceXml, String enlaceCdr) {

        public static Respuesta errorTemporal(String mensaje) {
            return new Respuesta(Resultado.ERROR_TEMPORAL, null, mensaje, null, null, null, null, null);
        }

        public static Respuesta noExiste() {
            return new Respuesta(Resultado.NO_EXISTE, null, null, null, null, null, null, null);
        }
    }
}
