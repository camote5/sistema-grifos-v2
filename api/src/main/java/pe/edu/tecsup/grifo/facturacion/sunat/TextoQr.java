package pe.edu.tecsup.grifo.facturacion.sunat;

import java.time.format.DateTimeFormatter;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico;

/** El contenido del código QR de la representación impresa, con el formato de SUNAT. */
final class TextoQr {

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private TextoQr() {
    }

    /** RUC|TIPO|SERIE|NUMERO|IGV|TOTAL|AAAA-MM-DD|TIPODOC|NUMDOC|HASH| */
    static String de(DocumentoElectronico doc, String hash) {
        return String.join("|", doc.emisor().ruc(), doc.tipo(), doc.serie(), String.valueOf(doc.numero()),
                doc.igv().toPlainString(), doc.total().toPlainString(), FECHA.format(doc.fechaEmision()),
                doc.cliente().tipo().codigoSunat(), doc.cliente().numero() == null ? "-" : doc.cliente().numero(),
                hash) + "|";
    }
}
