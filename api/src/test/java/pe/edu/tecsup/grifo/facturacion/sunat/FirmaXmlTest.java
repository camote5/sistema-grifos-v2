package pe.edu.tecsup.grifo.facturacion.sunat;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMValidateContext;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Firma XMLDSig del comprobante con el certificado de la empresa (docs/superpowers/specs/... 6.4). */
class FirmaXmlTest {

    @TempDir
    static Path dir;
    private static FirmaXml firma;

    @BeforeAll
    static void certificado() throws Exception {
        firma = FirmaXml.desdeArchivo(CertificadoDePrueba.generar(dir, "clave-prueba", 30),
                "clave-prueba".toCharArray());
    }

    private static boolean valida(byte[] xmlFirmado) throws Exception {
        Xml x = new Xml(xmlFirmado);
        NodeList firmas = x.documento.getElementsByTagNameNS(Xml.ESPACIOS.get("ds"), "Signature");
        DOMValidateContext contexto = new DOMValidateContext(firma.certificado().getPublicKey(), firmas.item(0));
        XMLSignature leida = XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(contexto);
        return leida.validate(contexto);
    }

    @Test
    void firmaVerificableConLaApiDeJava() throws Exception {
        assertThat(valida(firma.firmar(XmlUbl.generar(Documentos.boleta())).xml())).isTrue();
    }

    @Test
    void hashEsElDigestValue() throws Exception {
        FirmaXml.Firma f = firma.firmar(XmlUbl.generar(Documentos.boleta()));
        assertThat(f.hash()).isNotBlank().isEqualTo(new Xml(f.xml()).texto("//ds:DigestValue"));
    }

    @Test
    void laFirmaVaEnLaExtension() throws Exception {
        Xml x = new Xml(firma.firmar(XmlUbl.generar(Documentos.boleta())).xml());
        assertThat(x.texto("//ext:UBLExtensions/ext:UBLExtension/ext:ExtensionContent/ds:Signature/@Id"))
                .isEqualTo("SIGN-GRIFO");
        assertThat(x.cuenta("//ds:KeyInfo/ds:X509Data/ds:X509Certificate")).isEqualTo(1);
    }

    @Test
    void firmaValidaConCaracteresEspeciales() throws Exception {
        String nombre = "Ñandú & Hijos <S.A.C.> \"Lima\"";
        byte[] firmado = firma.firmar(XmlUbl.generar(Documentos.boletaA(nombre))).xml();
        assertThat(valida(firmado)).isTrue();
        assertThat(new Xml(firmado).texto("//cac:AccountingCustomerParty//cbc:RegistrationName")).isEqualTo(nombre);
    }

    /** Un certificado que vence con la API encendida no firma más: SUNAT rechazaría todo (2327). */
    @Test
    void noFirmaConUnCertificadoQueYaVencio() {
        java.time.Instant despues = firma.certificado().getNotAfter().toInstant().plusSeconds(60);
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> firma.firmar(XmlUbl.generar(Documentos.boleta()), despues))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("venció");
    }

    @Test
    void alterarElXmlRompeLaFirma() throws Exception {
        byte[] firmado = firma.firmar(XmlUbl.generar(Documentos.boleta())).xml();
        Xml x = new Xml(firmado);
        Element total = (Element) x.documento.getElementsByTagNameNS(XmlUbl.CBC, "PayableAmount").item(0);
        total.setTextContent("5.00");
        NodeList firmas = x.documento.getElementsByTagNameNS(Xml.ESPACIOS.get("ds"), "Signature");
        DOMValidateContext contexto = new DOMValidateContext(firma.certificado().getPublicKey(), firmas.item(0));
        assertThat(XMLSignatureFactory.getInstance("DOM").unmarshalXMLSignature(contexto).validate(contexto))
                .isFalse();
        assertThat(new String(firmado, StandardCharsets.UTF_8)).contains("50.00");
    }
}
