package pe.edu.tecsup.grifo.facturacion.sunat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * La constancia de recepción (CDR) de SUNAT: un ApplicationResponse dentro de un zip. codigo 0 es
 * aceptado; las notas (4000 en adelante) son observaciones; 2000–3999, rechazo.
 */
record Cdr(String codigo, String descripcion, List<String> notas) {

    static Cdr leer(byte[] zipCdr) {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(zipCdr))) {
            for (ZipEntry entrada = zip.getNextEntry(); entrada != null; entrada = zip.getNextEntry()) {
                if (entrada.getName().toLowerCase().endsWith(".xml")) {
                    return deXml(zip.readAllBytes());
                }
            }
        } catch (IOException error) {
            throw new IllegalArgumentException("El CDR no es un zip válido", error);
        }
        throw new IllegalArgumentException("El CDR no trae un XML");
    }

    private static Cdr deXml(byte[] xml) {
        try {
            DocumentBuilderFactory fabrica = DocumentBuilderFactory.newInstance();
            fabrica.setNamespaceAware(true);
            fabrica.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document documento = fabrica.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
            Element respuesta = (Element) documento.getElementsByTagNameNS(XmlUbl.CAC, "Response").item(0);
            List<String> notas = new ArrayList<>();
            NodeList hijos = documento.getDocumentElement().getChildNodes();
            for (int i = 0; i < hijos.getLength(); i++) {
                Node hijo = hijos.item(i);
                if (XmlUbl.CBC.equals(hijo.getNamespaceURI()) && "Note".equals(hijo.getLocalName())) {
                    notas.add(hijo.getTextContent().trim());
                }
            }
            return new Cdr(texto(respuesta, "ResponseCode"), texto(respuesta, "Description"), List.copyOf(notas));
        } catch (Exception error) {
            throw new IllegalArgumentException("El CDR no es un XML válido", error);
        }
    }

    private static String texto(Element padre, String nombre) {
        Node nodo = padre == null ? null : padre.getElementsByTagNameNS(XmlUbl.CBC, nombre).item(0);
        return nodo == null ? "" : nodo.getTextContent().trim();
    }
}
