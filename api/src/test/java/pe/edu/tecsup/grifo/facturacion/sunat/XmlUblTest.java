package pe.edu.tecsup.grifo.facturacion.sunat;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico;

/** XML UBL 2.1 que GRIFO envía a SUNAT (docs/superpowers/specs/2026-11-03-emisor-see-sunat-design.md 6.3). */
class XmlUblTest {

    private static Xml xml(DocumentoElectronico doc) throws Exception {
        return new Xml(XmlUbl.generar(doc));
    }

    @Test
    void boletaTieneLosDatosDeSunat() throws Exception {
        Xml x = xml(Documentos.boleta());
        assertThat(x.cuenta("/inv:Invoice")).isEqualTo(1);
        assertThat(x.texto("/inv:Invoice/cbc:UBLVersionID")).isEqualTo("2.1");
        assertThat(x.texto("/inv:Invoice/cbc:CustomizationID")).isEqualTo("2.0");
        assertThat(x.texto("/inv:Invoice/cbc:ID")).isEqualTo("B001-4");
        assertThat(x.texto("/inv:Invoice/cbc:InvoiceTypeCode")).isEqualTo("03");
        assertThat(x.texto("/inv:Invoice/cbc:InvoiceTypeCode/@listID")).isEqualTo("0101");
        assertThat(x.texto("/inv:Invoice/cbc:IssueDate")).isEqualTo("2026-11-03");
        assertThat(x.texto("/inv:Invoice/cbc:DocumentCurrencyCode")).isEqualTo("PEN");
        assertThat(x.texto("/inv:Invoice/cac:LegalMonetaryTotal/cbc:PayableAmount")).isEqualTo("50.00");
        assertThat(x.texto("/inv:Invoice/cac:LegalMonetaryTotal/cbc:PayableAmount/@currencyID")).isEqualTo("PEN");
        assertThat(x.texto("/inv:Invoice/cac:TaxTotal/cbc:TaxAmount")).isEqualTo("7.63");
        assertThat(x.texto("/inv:Invoice/cac:TaxTotal/cac:TaxSubtotal/cac:TaxCategory/cac:TaxScheme/cbc:ID"))
                .isEqualTo("1000");
        assertThat(x.texto("/inv:Invoice/cbc:Note[@languageLocaleID='1000']")).isEqualTo("CINCUENTA CON 00/100 SOLES");
        assertThat(x.texto("/inv:Invoice/cac:InvoiceLine/cbc:InvoicedQuantity/@unitCode")).isEqualTo("GLL");
        assertThat(x.texto("/inv:Invoice/cac:InvoiceLine/cac:TaxTotal/cac:TaxSubtotal/cac:TaxCategory"
                + "/cbc:TaxExemptionReasonCode")).isEqualTo("10");
        assertThat(x.texto("/inv:Invoice/cac:AccountingSupplierParty/cac:Party/cac:PartyIdentification/cbc:ID"))
                .isEqualTo("20600000005");
        assertThat(x.texto("//cac:RegistrationAddress/cbc:AddressTypeCode")).isEqualTo("0000");
        assertThat(x.cuenta("/inv:Invoice/ext:UBLExtensions/ext:UBLExtension/ext:ExtensionContent")).isEqualTo(1);
        assertThat(x.texto("/inv:Invoice/cac:Signature/cbc:ID")).isEqualTo("SIGN-GRIFO");
        assertThat(x.texto("/inv:Invoice/cac:Signature/cac:DigitalSignatureAttachment/cac:ExternalReference/cbc:URI"))
                .isEqualTo("#SIGN-GRIFO");
    }

    @Test
    void facturaLlevaElRucDelCliente() throws Exception {
        Xml x = xml(Documentos.factura());
        String id = "/inv:Invoice/cac:AccountingCustomerParty/cac:Party/cac:PartyIdentification/cbc:ID";
        assertThat(x.texto(id)).isEqualTo("20601234565");
        assertThat(x.texto(id + "/@schemeID")).isEqualTo("6");
        assertThat(x.texto("/inv:Invoice/cbc:InvoiceTypeCode")).isEqualTo("01");
    }

    @Test
    void facturaACreditoDeclaraLaCuota() throws Exception {
        DocumentoElectronico f = Documentos.factura();
        DocumentoElectronico aCredito = new DocumentoElectronico(f.emisor(), f.tipo(), f.serie(), f.numero(),
                f.fechaEmision(), f.cliente(), f.moneda(), f.gravada(), f.igv(), f.total(), f.lineas(), null,
                f.tasaIgv(), new DocumentoElectronico.FormaPago(new BigDecimal("33.00"),
                        java.time.LocalDate.of(2026, 12, 1)));
        Xml x = xml(aCredito);
        assertThat(x.cuenta("/inv:Invoice/cac:PaymentTerms")).isEqualTo(2);
        assertThat(x.texto("/inv:Invoice/cac:PaymentTerms[1]/cbc:ID")).isEqualTo("FormaPago");
        assertThat(x.texto("/inv:Invoice/cac:PaymentTerms[1]/cbc:PaymentMeansID")).isEqualTo("Credito");
        assertThat(x.texto("/inv:Invoice/cac:PaymentTerms[1]/cbc:Amount")).isEqualTo("33.00");
        assertThat(x.texto("/inv:Invoice/cac:PaymentTerms[1]/cbc:Amount/@currencyID")).isEqualTo("PEN");
        assertThat(x.texto("/inv:Invoice/cac:PaymentTerms[2]/cbc:PaymentMeansID")).isEqualTo("Cuota001");
        assertThat(x.texto("/inv:Invoice/cac:PaymentTerms[2]/cbc:Amount")).isEqualTo("33.00");
        assertThat(x.texto("/inv:Invoice/cac:PaymentTerms[2]/cbc:PaymentDueDate")).isEqualTo("2026-12-01");
    }

    @Test
    void facturaAlContadoSigueIgual() throws Exception {
        Xml x = xml(Documentos.factura());
        assertThat(x.cuenta("/inv:Invoice/cac:PaymentTerms")).isEqualTo(1);
        assertThat(x.texto("/inv:Invoice/cac:PaymentTerms/cbc:PaymentMeansID")).isEqualTo("Contado");
    }

    @Test
    void notaDeCreditoReferenciaAlOriginal() throws Exception {
        Xml x = xml(Documentos.notaDeBoleta());
        assertThat(x.cuenta("/cn:CreditNote")).isEqualTo(1);
        assertThat(x.texto("/cn:CreditNote/cbc:ID")).isEqualTo("BC01-1");
        assertThat(x.texto("/cn:CreditNote/cac:BillingReference/cac:InvoiceDocumentReference/cbc:ID"))
                .isEqualTo("B001-4");
        assertThat(x.texto("/cn:CreditNote/cac:BillingReference/cac:InvoiceDocumentReference/cbc:DocumentTypeCode"))
                .isEqualTo("03");
        assertThat(x.texto("/cn:CreditNote/cac:DiscrepancyResponse/cbc:ResponseCode")).isEqualTo("01");
        assertThat(x.texto("/cn:CreditNote/cac:CreditNoteLine/cbc:CreditedQuantity/@unitCode")).isEqualTo("GLL");
        assertThat(x.texto("/cn:CreditNote/cac:LegalMonetaryTotal/cbc:PayableAmount")).isEqualTo("50.00");
    }

    @Test
    void ubigeoYTasaDelEmisor() throws Exception {
        Xml x = xml(Documentos.boleta());
        assertThat(x.texto("//cac:AccountingSupplierParty//cac:RegistrationAddress/cbc:ID")).isEqualTo("150101");
        assertThat(x.texto("//cac:InvoiceLine/cac:TaxTotal/cac:TaxSubtotal/cac:TaxCategory/cbc:Percent"))
                .isEqualTo("18.00");
        DocumentoElectronico b = Documentos.boleta();
        DocumentoElectronico otraTasa = new DocumentoElectronico(b.emisor(), b.tipo(), b.serie(), b.numero(),
                b.fechaEmision(), b.cliente(), b.moneda(), b.gravada(), b.igv(), b.total(), b.lineas(), null,
                new BigDecimal("0.10"), null);
        assertThat(xml(otraTasa).texto("//cac:InvoiceLine/cac:TaxTotal/cac:TaxSubtotal/cac:TaxCategory/cbc:Percent"))
                .isEqualTo("10.00");
    }

    @Test
    void nombreSinCerosALaIzquierda() {
        assertThat(XmlUbl.nombre(Documentos.boleta())).isEqualTo("20600000005-03-B001-4");
        assertThat(XmlUbl.nombre(Documentos.factura())).isEqualTo("20600000005-01-F001-312");
    }

    @Test
    void totalesCuadranConElComprobante() throws Exception {
        DocumentoElectronico doc = Documentos.dosLineas();
        Xml x = xml(doc);
        BigDecimal suma = new BigDecimal(x.texto("/inv:Invoice/cac:InvoiceLine[1]/cbc:LineExtensionAmount"))
                .add(new BigDecimal(x.texto("/inv:Invoice/cac:InvoiceLine[2]/cbc:LineExtensionAmount")));
        assertThat(suma).isEqualByComparingTo(doc.gravada());
        assertThat(new BigDecimal(x.texto("/inv:Invoice/cac:LegalMonetaryTotal/cbc:LineExtensionAmount")))
                .isEqualByComparingTo(doc.gravada());
        assertThat(new BigDecimal(x.texto("/inv:Invoice/cac:LegalMonetaryTotal/cbc:PayableAmount")))
                .isEqualByComparingTo(doc.total());
        assertThat(x.texto("/inv:Invoice/cac:InvoiceLine[1]/cbc:InvoicedQuantity/@unitCode")).isEqualTo("MTQ");
    }
}
