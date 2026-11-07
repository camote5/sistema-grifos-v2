package pe.edu.tecsup.grifo.facturacion.sunat;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.format.DateTimeFormatter;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import pe.edu.tecsup.grifo.facturacion.DatosCliente;
import pe.edu.tecsup.grifo.facturacion.DocumentoCliente;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Emisor;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Linea;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Referencia;

/**
 * El XML UBL 2.1 que se envía a SUNAT (SEE-Del Contribuyente, docs/v2/backend.md 4.4): Invoice para
 * facturas (01) y boletas (03), CreditNote para notas de crédito (07). Sale sin firmar, con el lugar
 * de la firma (ext:ExtensionContent) vacío. Los montos se copian del comprobante, no se recalculan.
 */
final class XmlUbl {

    static final String FIRMA = "SIGN-GRIFO";

    private static final String INVOICE = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
    private static final String CREDIT_NOTE = "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2";
    static final String CAC = "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2";
    static final String CBC = "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";
    static final String EXT = "urn:oasis:names:specification:ubl:schema:xsd:CommonExtensionComponents-2";
    private static final String DS = "http://www.w3.org/2000/09/xmldsig#";
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter HORA = DateTimeFormatter.ofPattern("HH:mm:ss");

    private final Document xml;
    private final String moneda;
    /** La tasa del IGV configurada, en porcentaje: 0.18 → "18.00". */
    private String tasa;

    private XmlUbl(Document xml, String moneda) {
        this.xml = xml;
        this.moneda = moneda;
    }

    /** RUC-TIPO-SERIE-NUMERO, el número sin ceros a la izquierda: 20600000005-03-B001-4. */
    static String nombre(DocumentoElectronico doc) {
        return doc.emisor().ruc() + "-" + doc.tipo() + "-" + id(doc.serie(), doc.numero());
    }

    static byte[] generar(DocumentoElectronico doc) {
        try {
            DocumentBuilderFactory fabrica = DocumentBuilderFactory.newInstance();
            fabrica.setNamespaceAware(true);
            Document xml = fabrica.newDocumentBuilder().newDocument();
            new XmlUbl(xml, doc.moneda()).armar(doc);
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            var transformador = TransformerFactory.newInstance().newTransformer();
            transformador.setOutputProperty(OutputKeys.ENCODING, StandardCharsets.UTF_8.name());
            transformador.setOutputProperty(OutputKeys.STANDALONE, "no");
            transformador.transform(new DOMSource(xml), new StreamResult(salida));
            return salida.toByteArray();
        } catch (ParserConfigurationException | TransformerException error) {
            throw new IllegalStateException("No se pudo armar el XML del comprobante", error);
        }
    }

    private static String id(String serie, int numero) {
        return serie + "-" + numero;
    }

    private void armar(DocumentoElectronico doc) {
        boolean nota = "07".equals(doc.tipo());
        Element raiz = xml.createElementNS(nota ? CREDIT_NOTE : INVOICE, nota ? "CreditNote" : "Invoice");
        raiz.setAttribute("xmlns:cac", CAC);
        raiz.setAttribute("xmlns:cbc", CBC);
        raiz.setAttribute("xmlns:ext", EXT);
        raiz.setAttribute("xmlns:ds", DS);
        xml.appendChild(raiz);

        Element extension = ext(ext(raiz, "UBLExtensions"), "UBLExtension");
        ext(extension, "ExtensionContent");
        cbc(raiz, "UBLVersionID", "2.1");
        cbc(raiz, "CustomizationID", "2.0");
        cbc(raiz, "ID", id(doc.serie(), doc.numero()));
        cbc(raiz, "IssueDate", FECHA.format(doc.fechaEmision()));
        cbc(raiz, "IssueTime", HORA.format(doc.fechaEmision()));
        if (!nota) {
            cbc(raiz, "InvoiceTypeCode", doc.tipo()).setAttribute("listID", "0101");  // venta interna
        }
        cbc(raiz, "Note", MontoEnLetras.deSoles(doc.total())).setAttribute("languageLocaleID", "1000");
        cbc(raiz, "DocumentCurrencyCode", moneda);
        if (nota) {
            referencia(raiz, doc.referencia());
        }
        firma(raiz, doc.emisor());
        emisor(raiz, doc.emisor());
        cliente(raiz, doc.cliente());
        if ("01".equals(doc.tipo()) && doc.formaPago() == null) {
            Element pago = cac(raiz, "PaymentTerms");
            cbc(pago, "ID", "FormaPago");
            cbc(pago, "PaymentMeansID", "Contado");
        } else if ("01".equals(doc.tipo())) {
            // A crédito: el monto pendiente y una sola cuota con su vencimiento.
            Element pago = cac(raiz, "PaymentTerms");
            cbc(pago, "ID", "FormaPago");
            cbc(pago, "PaymentMeansID", "Credito");
            monto(pago, "Amount", doc.formaPago().montoPendiente());
            Element cuota = cac(raiz, "PaymentTerms");
            cbc(cuota, "ID", "FormaPago");
            cbc(cuota, "PaymentMeansID", "Cuota001");
            monto(cuota, "Amount", doc.formaPago().montoPendiente());
            cbc(cuota, "PaymentDueDate", FECHA.format(doc.formaPago().vencimiento()));
        }
        tasa = doc.tasaIgv().movePointRight(2).setScale(2, RoundingMode.HALF_UP).toPlainString();
        impuesto(raiz, doc.gravada(), doc.igv(), false);
        Element totales = cac(raiz, "LegalMonetaryTotal");
        monto(totales, "LineExtensionAmount", doc.gravada());
        monto(totales, "TaxInclusiveAmount", doc.total());
        monto(totales, "PayableAmount", doc.total());
        int numero = 1;
        for (Linea linea : doc.lineas()) {
            linea(raiz, linea, numero++, nota);
        }
    }

    private void referencia(Element raiz, Referencia ref) {
        Element discrepancia = cac(raiz, "DiscrepancyResponse");
        cbc(discrepancia, "ReferenceID", id(ref.serie(), ref.numero()));
        cbc(discrepancia, "ResponseCode", ref.motivoCodigo());
        cbc(discrepancia, "Description", ref.motivoDescripcion());
        Element documento = cac(cac(raiz, "BillingReference"), "InvoiceDocumentReference");
        cbc(documento, "ID", id(ref.serie(), ref.numero()));
        cbc(documento, "DocumentTypeCode", ref.tipo());
    }

    private void firma(Element raiz, Emisor emisor) {
        Element firma = cac(raiz, "Signature");
        cbc(firma, "ID", FIRMA);
        Element firmante = cac(firma, "SignatoryParty");
        cbc(cac(firmante, "PartyIdentification"), "ID", emisor.ruc());
        cbc(cac(firmante, "PartyName"), "Name", emisor.razonSocial());
        cbc(cac(cac(firma, "DigitalSignatureAttachment"), "ExternalReference"), "URI", "#" + FIRMA);
    }

    private void emisor(Element raiz, Emisor emisor) {
        Element parte = cac(cac(raiz, "AccountingSupplierParty"), "Party");
        cbc(cac(parte, "PartyIdentification"), "ID", emisor.ruc()).setAttribute("schemeID", "6");
        if (emisor.nombreComercial() != null) {
            cbc(cac(parte, "PartyName"), "Name", emisor.nombreComercial());
        }
        Element legal = cac(parte, "PartyLegalEntity");
        cbc(legal, "RegistrationName", emisor.razonSocial());
        Element direccion = cac(legal, "RegistrationAddress");
        if (emisor.ubigeo() != null) {
            cbc(direccion, "ID", emisor.ubigeo()).setAttribute("schemeName", "Ubigeos");
        }
        cbc(direccion, "AddressTypeCode", emisor.codigoEstablecimiento());
        String linea = emisor.direccionEstablecimiento() != null ? emisor.direccionEstablecimiento()
                : emisor.direccionFiscal();
        cbc(cac(direccion, "AddressLine"), "Line", linea);
    }

    private void cliente(Element raiz, DatosCliente cliente) {
        Element parte = cac(cac(raiz, "AccountingCustomerParty"), "Party");
        boolean sinDocumento = cliente.tipo() == DocumentoCliente.NINGUNO;
        cbc(cac(parte, "PartyIdentification"), "ID", sinDocumento ? "-" : cliente.numero())
                .setAttribute("schemeID", cliente.tipo().codigoSunat());
        cbc(cac(parte, "PartyLegalEntity"), "RegistrationName", sinDocumento ? "CLIENTES VARIOS" : cliente.nombre());
    }

    private void impuesto(Element padre, BigDecimal gravada, BigDecimal igv, boolean conAfectacion) {
        Element total = cac(padre, "TaxTotal");
        monto(total, "TaxAmount", igv);
        Element subtotal = cac(total, "TaxSubtotal");
        monto(subtotal, "TaxableAmount", gravada);
        monto(subtotal, "TaxAmount", igv);
        Element categoria = cac(subtotal, "TaxCategory");
        if (conAfectacion) {
            cbc(categoria, "Percent", tasa);
            cbc(categoria, "TaxExemptionReasonCode", "10");  // gravado, operación onerosa (catálogo 07)
        }
        Element esquema = cac(categoria, "TaxScheme");
        cbc(esquema, "ID", "1000");  // IGV (catálogo 05)
        cbc(esquema, "Name", "IGV");
        cbc(esquema, "TaxTypeCode", "VAT");
    }

    private void linea(Element raiz, Linea linea, int numero, boolean nota) {
        Element item = cac(raiz, nota ? "CreditNoteLine" : "InvoiceLine");
        cbc(item, "ID", String.valueOf(numero));
        cbc(item, nota ? "CreditedQuantity" : "InvoicedQuantity", linea.cantidad().toPlainString())
                .setAttribute("unitCode", linea.unidad());
        monto(item, "LineExtensionAmount", linea.gravada());
        Element precio = cac(cac(item, "PricingReference"), "AlternativeConditionPrice");
        cbc(precio, "PriceAmount", linea.precioUnitario().toPlainString()).setAttribute("currencyID", moneda);
        cbc(precio, "PriceTypeCode", "01");  // precio unitario con IGV (catálogo 16)
        impuesto(item, linea.gravada(), linea.igv(), true);
        Element producto = cac(item, "Item");
        cbc(producto, "Description", linea.descripcion());
        cbc(cac(producto, "SellersItemIdentification"), "ID", linea.codigo());
        cbc(cac(item, "Price"), "PriceAmount", linea.valorUnitario().toPlainString()).setAttribute("currencyID", moneda);
    }

    private Element monto(Element padre, String nombre, BigDecimal valor) {
        Element e = cbc(padre, nombre, valor.setScale(2, RoundingMode.HALF_UP).toPlainString());
        e.setAttribute("currencyID", moneda);
        return e;
    }

    private Element cac(Element padre, String nombre) {
        return hijo(padre, CAC, "cac:" + nombre, null);
    }

    private Element cbc(Element padre, String nombre, String texto) {
        return hijo(padre, CBC, "cbc:" + nombre, texto);
    }

    private Element ext(Element padre, String nombre) {
        return hijo(padre, EXT, "ext:" + nombre, null);
    }

    private Element hijo(Element padre, String espacio, String nombre, String texto) {
        Element e = xml.createElementNS(espacio, nombre);
        if (texto != null) {
            e.setTextContent(texto);
        }
        padre.appendChild(e);
        return e;
    }
}
