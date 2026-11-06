package pe.edu.tecsup.grifo.facturacion.sunat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import javax.xml.crypto.dsig.CanonicalizationMethod;
import javax.xml.crypto.dsig.DigestMethod;
import javax.xml.crypto.dsig.Reference;
import javax.xml.crypto.dsig.SignatureMethod;
import javax.xml.crypto.dsig.SignedInfo;
import javax.xml.crypto.dsig.Transform;
import javax.xml.crypto.dsig.XMLSignature;
import javax.xml.crypto.dsig.XMLSignatureFactory;
import javax.xml.crypto.dsig.dom.DOMSignContext;
import javax.xml.crypto.dsig.keyinfo.KeyInfo;
import javax.xml.crypto.dsig.keyinfo.KeyInfoFactory;
import javax.xml.crypto.dsig.spec.C14NMethodParameterSpec;
import javax.xml.crypto.dsig.spec.TransformParameterSpec;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Node;

/**
 * Firma XMLDSig "enveloped" del comprobante con el certificado digital de la empresa (PKCS#12), dentro
 * de ext:UBLExtensions, como pide SUNAT. RSA-SHA256, digest SHA-256 y C14N inclusiva. El hash del
 * comprobante es el DigestValue: el mismo que va en el ticket y en el QR.
 */
final class FirmaXml {

    record Firma(byte[] xml, String hash) {
    }

    private final PrivateKey clave;
    private final X509Certificate certificado;

    private FirmaXml(PrivateKey clave, X509Certificate certificado) {
        this.clave = clave;
        this.certificado = certificado;
    }

    static FirmaXml desdeArchivo(Path p12, char[] clave) throws GeneralSecurityException, IOException {
        KeyStore almacen = KeyStore.getInstance("PKCS12");
        try (InputStream entrada = Files.newInputStream(p12)) {
            almacen.load(entrada, clave);
        }
        for (String alias : Collections.list(almacen.aliases())) {
            if (almacen.isKeyEntry(alias)) {
                X509Certificate certificado = (X509Certificate) almacen.getCertificate(alias);
                certificado.checkValidity();
                return new FirmaXml((PrivateKey) almacen.getKey(alias, clave), certificado);
            }
        }
        throw new GeneralSecurityException("El archivo no tiene una clave privada");
    }

    X509Certificate certificado() {
        return certificado;
    }

    Firma firmar(byte[] xml) {
        return firmar(xml, java.time.Instant.now());
    }

    /**
     * Se verifica la vigencia en cada firma: si el certificado vence con la API encendida, SUNAT
     * rechazaría todo (2327). Así el comprobante queda sin firmar y en cola, con su alerta.
     */
    Firma firmar(byte[] xml, java.time.Instant ahora) {
        try {
            certificado.checkValidity(java.util.Date.from(ahora));
        } catch (java.security.cert.CertificateException error) {
            throw new IllegalStateException("El certificado digital venció o aún no es válido", error);
        }
        try {
            DocumentBuilderFactory fabrica = DocumentBuilderFactory.newInstance();
            fabrica.setNamespaceAware(true);
            fabrica.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document documento = fabrica.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
            Node lugar = documento.getElementsByTagNameNS(XmlUbl.EXT, "ExtensionContent").item(0);
            if (lugar == null) {
                throw new IllegalArgumentException("El XML no tiene ext:ExtensionContent para la firma");
            }

            XMLSignatureFactory dsig = XMLSignatureFactory.getInstance("DOM");
            Reference referencia = dsig.newReference("", dsig.newDigestMethod(DigestMethod.SHA256, null),
                    List.of(dsig.newTransform(Transform.ENVELOPED, (TransformParameterSpec) null)), null, null);
            SignedInfo datos = dsig.newSignedInfo(
                    dsig.newCanonicalizationMethod(CanonicalizationMethod.INCLUSIVE, (C14NMethodParameterSpec) null),
                    dsig.newSignatureMethod(SignatureMethod.RSA_SHA256, null), List.of(referencia));
            KeyInfoFactory llaves = dsig.getKeyInfoFactory();
            KeyInfo info = llaves.newKeyInfo(List.of(llaves.newX509Data(List.of(certificado))));
            XMLSignature firma = dsig.newXMLSignature(datos, info, null, XmlUbl.FIRMA, null);
            DOMSignContext contexto = new DOMSignContext(clave, lugar);
            contexto.setDefaultNamespacePrefix("ds");
            firma.sign(contexto);

            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            var transformador = TransformerFactory.newInstance().newTransformer();
            transformador.setOutputProperty(OutputKeys.ENCODING, StandardCharsets.UTF_8.name());
            transformador.transform(new DOMSource(documento), new StreamResult(salida));
            String hash = Base64.getEncoder().encodeToString(referencia.getDigestValue());
            return new Firma(salida.toByteArray(), hash);
        } catch (Exception error) {
            throw new IllegalStateException("No se pudo firmar el comprobante: " + error.getMessage(), error);
        }
    }
}
