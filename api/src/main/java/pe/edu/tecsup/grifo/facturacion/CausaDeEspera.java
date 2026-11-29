package pe.edu.tecsup.grifo.facturacion;

/**
 * Por qué un comprobante en cola no se entregó a SUNAT (docs/v2/backend.md 4.4). Código fijo que se guarda en
 * comprobante.causa_espera y se entrega en GET /comprobantes/envios.
 */
public enum CausaDeEspera {
    /** Sin conexión, tiempo agotado o error de red: no hubo respuesta. */
    SIN_RESPUESTA,
    /** SUNAT respondió pero no atendió: Fault 0100–0999 o sin código, HTTP sin SOAP, CDR sin código. */
    SUNAT_NO_ATIENDE,
    /** No se pudo firmar el XML (sin certificado válido o falla al firmar). */
    SIN_FIRMAR,
    /** Sin los datos de la empresa emisora no se arma el documento. */
    FALTAN_DATOS_EMPRESA,
    /** No se sabe si SUNAT lo recibió y no hay cómo confirmarlo. */
    EN_DUDA,
    /** Cualquier otro fallo inesperado. */
    OTRA
}
