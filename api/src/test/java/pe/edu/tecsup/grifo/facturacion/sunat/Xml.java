package pe.edu.tecsup.grifo.facturacion.sunat;

import java.io.ByteArrayInputStream;
import java.util.Iterator;
import java.util.Map;
import javax.xml.XMLConstants;
import javax.xml.namespace.NamespaceContext;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;

/** XPath con los espacios de nombres de UBL y de la firma, para las pruebas. */
final class Xml {

    static final Map<String, String> ESPACIOS = Map.of(
            "inv", "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2",
            "cn", "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2",
            "cac", "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2",
            "cbc", "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2",
            "ext", "urn:oasis:names:specification:ubl:schema:xsd:CommonExtensionComponents-2",
            "ds", "http://www.w3.org/2000/09/xmldsig#",
            "ar", "urn:oasis:names:specification:ubl:schema:xsd:ApplicationResponse-2");

    final Document documento;
    private final XPath xpath;

    Xml(byte[] bytes) throws Exception {
        DocumentBuilderFactory fabrica = DocumentBuilderFactory.newInstance();
        fabrica.setNamespaceAware(true);
        documento = fabrica.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
        xpath = XPathFactory.newInstance().newXPath();
        xpath.setNamespaceContext(new NamespaceContext() {
            public String getNamespaceURI(String prefijo) {
                return ESPACIOS.getOrDefault(prefijo, XMLConstants.NULL_NS_URI);
            }

            public String getPrefix(String uri) {
                return null;
            }

            public Iterator<String> getPrefixes(String uri) {
                return null;
            }
        });
    }

    String texto(String expresion) throws Exception {
        return xpath.evaluate(expresion, documento);
    }

    int cuenta(String expresion) throws Exception {
        return ((NodeList) xpath.evaluate(expresion, documento, XPathConstants.NODESET)).getLength();
    }
}
