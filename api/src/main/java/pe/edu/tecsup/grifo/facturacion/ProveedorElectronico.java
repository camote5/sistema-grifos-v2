package pe.edu.tecsup.grifo.facturacion;

import java.time.OffsetDateTime;
import java.util.Optional;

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

    /** Si firma el XML en GRIFO (SEE-Del Contribuyente); el simulador no firma nada. */
    default boolean firmaLocal() {
        return false;
    }

    /** Arma y firma el XML; solo los que firman localmente. No usa la red. */
    default Firmado firmar(DocumentoElectronico documento) {
        throw new UnsupportedOperationException("Este proveedor no firma localmente");
    }

    /** Envía el XML ya firmado y guardado, sin volver a generarlo. */
    default Respuesta enviarFirmado(DocumentoElectronico documento, Firmado firmado) {
        return enviar(documento);
    }

    /** Cuándo vence el certificado digital, si el proveedor usa uno. */
    default Optional<OffsetDateTime> venceCertificado() {
        return Optional.empty();
    }

    /** Lo más que puede durar un intento (consulta, envío y consulta); cero si es instantáneo. */
    default java.time.Duration tiempoMaximo() {
        return java.time.Duration.ZERO;
    }

    /** Usa certificado y no tiene uno válido: no puede firmar. */
    default boolean faltaCertificado() {
        return false;
    }

    enum Resultado {
        ACEPTADO, OBSERVADO, RECHAZADO, NO_EXISTE, ERROR_TEMPORAL,
        /** SUNAT dice que ya lo tiene registrado, o no se pudo confirmar si llegó. */
        EN_DUDA,
        /** El proveedor no tiene servicio de consulta (el beta de SUNAT). */
        NO_DISPONIBLE
    }

    /** causa: por qué sigue en cola; solo con ERROR_TEMPORAL y EN_DUDA, nula en las demás. */
    record Respuesta(Resultado resultado, String codigo, String mensaje, String hash, String qr, String enlacePdf,
            String enlaceXml, String enlaceCdr, byte[] cdr, CausaDeEspera causa) {

        public Respuesta(Resultado resultado, String codigo, String mensaje, String hash, String qr, String enlacePdf,
                String enlaceXml, String enlaceCdr, byte[] cdr) {
            this(resultado, codigo, mensaje, hash, qr, enlacePdf, enlaceXml, enlaceCdr, cdr, null);
        }

        public static Respuesta errorTemporal(CausaDeEspera causa, String mensaje) {
            return new Respuesta(Resultado.ERROR_TEMPORAL, null, mensaje, null, null, null, null, null, null, causa);
        }

        public static Respuesta noExiste() {
            return new Respuesta(Resultado.NO_EXISTE, null, null, null, null, null, null, null, null);
        }

        public static Respuesta enDuda(String codigo, String mensaje) {
            return new Respuesta(Resultado.EN_DUDA, codigo, mensaje, null, null, null, null, null, null,
                    CausaDeEspera.EN_DUDA);
        }

        public static Respuesta noDisponible() {
            return new Respuesta(Resultado.NO_DISPONIBLE, null, null, null, null, null, null, null, null);
        }
    }

    /** El XML firmado listo para enviar: nombre del archivo (sin extensión), bytes, hash y texto del QR. */
    record Firmado(String nombre, byte[] xml, String hash, String qr) {
    }
}
