package pe.edu.tecsup.grifo.facturacion.sunat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Node;

/**
 * El servicio web SOAP de SUNAT (billService y su consulta), con usuario SOL por WS-Security. Una
 * respuesta que no es SOAP, un error HTTP sin Fault o un tiempo agotado son IOException: fallas
 * temporales. Un SOAP Fault es FallaSunat, con su código.
 */
class ClienteSunat {

    record EstadoCdr(String codigo, String mensaje, byte[] cdr) {
    }

    /** SUNAT respondió, pero no con un resultado: HTTP sin SOAP, HTTP de error sin Fault o respuesta vacía. */
    static class SinAtencion extends IOException {
        SinAtencion(String mensaje) {
            super(mensaje);
        }
    }

    private static final String SOAP = "http://schemas.xmlsoap.org/soap/envelope/";

    private final URI servicio;
    private final URI consulta;
    private final String usuario;
    private final String clave;
    private final Duration respuesta;
    private final HttpClient http;

    /** usuario: RUC + usuario SOL (20600000005MODDATOS). consulta null: sin servicio de consulta. */
    ClienteSunat(URI servicio, URI consulta, String usuario, String clave, Duration conexion, Duration respuesta) {
        this.servicio = servicio;
        this.consulta = consulta;
        this.usuario = usuario;
        this.clave = clave;
        this.respuesta = respuesta;
        this.http = HttpClient.newBuilder().connectTimeout(conexion).build();
    }

    /** Envía el XML firmado como nombre.xml dentro de nombre.zip y devuelve el zip del CDR. */
    byte[] enviar(String nombre, byte[] xmlFirmado) throws FallaSunat, IOException {
        String cuerpo = "<ser:sendBill><fileName>" + nombre + ".zip</fileName><contentFile>"
                + Base64.getEncoder().encodeToString(zip(nombre + ".xml", xmlFirmado))
                + "</contentFile></ser:sendBill>";
        Document respuestaSoap = llamar(servicio, cuerpo);
        String cdr = texto(respuestaSoap, "applicationResponse");
        if (cdr == null) {
            throw new SinAtencion("SUNAT respondió sin CDR");
        }
        return Base64.getMimeDecoder().decode(cdr);
    }

    EstadoCdr consultarCdr(String ruc, String tipo, String serie, int numero) throws FallaSunat, IOException {
        if (consulta == null) {
            throw new IllegalStateException("No hay servicio de consulta configurado");
        }
        String cuerpo = "<ser:getStatusCdr><rucComprobante>" + ruc + "</rucComprobante><tipoComprobante>" + tipo
                + "</tipoComprobante><serieComprobante>" + serie + "</serieComprobante><numeroComprobante>" + numero
                + "</numeroComprobante></ser:getStatusCdr>";
        Document respuestaSoap = llamar(consulta, cuerpo);
        String contenido = texto(respuestaSoap, "content");
        return new EstadoCdr(texto(respuestaSoap, "statusCode"), texto(respuestaSoap, "statusMessage"),
                contenido == null || contenido.isBlank() ? null : Base64.getMimeDecoder().decode(contenido));
    }

    private Document llamar(URI destino, String operacion) throws FallaSunat, IOException {
        String sobre = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><soapenv:Envelope xmlns:soapenv=\"" + SOAP + "\" "
                + "xmlns:ser=\"http://service.sunat.gob.pe\" xmlns:wsse=\"http://docs.oasis-open.org/wss/2004/01/"
                + "oasis-200401-wss-wssecurity-secext-1.0.xsd\"><soapenv:Header><wsse:Security><wsse:UsernameToken>"
                + "<wsse:Username>" + escapar(usuario) + "</wsse:Username><wsse:Password Type=\"http://docs.oasis-open"
                + ".org/wss/2004/01/oasis-200401-wss-username-token-profile-1.0#PasswordText\">" + escapar(clave)
                + "</wsse:Password></wsse:UsernameToken></wsse:Security></soapenv:Header><soapenv:Body>" + operacion
                + "</soapenv:Body></soapenv:Envelope>";
        HttpRequest pedido = HttpRequest.newBuilder(destino).timeout(respuesta)
                .header("Content-Type", "text/xml; charset=utf-8").header("SOAPAction", "")
                .POST(HttpRequest.BodyPublishers.ofString(sobre, StandardCharsets.UTF_8)).build();
        HttpResponse<byte[]> recibido;
        try {
            recibido = http.send(pedido, HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("Envío interrumpido", error);
        }
        Document documento = leer(recibido.body());
        if (documento == null) {
            throw new SinAtencion("SUNAT respondió HTTP " + recibido.statusCode() + " sin SOAP");
        }
        Node falla = documento.getElementsByTagNameNS(SOAP, "Fault").item(0);
        if (falla != null) {
            throw new FallaSunat(texto(documento, "faultcode"), texto(documento, "faultstring"));
        }
        if (recibido.statusCode() != 200) {
            throw new SinAtencion("SUNAT respondió HTTP " + recibido.statusCode());
        }
        return documento;
    }

    private static Document leer(byte[] cuerpo) {
        try {
            DocumentBuilderFactory fabrica = DocumentBuilderFactory.newInstance();
            fabrica.setNamespaceAware(true);
            fabrica.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document documento = fabrica.newDocumentBuilder().parse(new ByteArrayInputStream(cuerpo));
            return SOAP.equals(documento.getDocumentElement().getNamespaceURI()) ? documento : null;
        } catch (Exception error) {
            return null;
        }
    }

    /** El texto del primer elemento con ese nombre local, sin importar su espacio de nombres. */
    private static String texto(Document documento, String nombre) {
        Node nodo = documento.getElementsByTagNameNS("*", nombre).item(0);
        return nodo == null ? null : nodo.getTextContent().trim();
    }

    private static byte[] zip(String entrada, byte[] contenido) throws IOException {
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(salida)) {
            zip.putNextEntry(new ZipEntry(entrada));
            zip.write(contenido);
        }
        return salida.toByteArray();
    }

    private static String escapar(String texto) {
        return texto == null ? "" : texto.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
