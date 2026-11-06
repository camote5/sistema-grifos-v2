package pe.edu.tecsup.grifo.facturacion.sunat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Un servicio web que imita a SUNAT en un puerto libre de esta máquina, para probar sin internet.
 * Las respuestas de sendBill se encolan y la última se repite; getStatusCdr tiene su propia respuesta.
 */
public final class SunatDePrueba implements AutoCloseable {

    private record Salida(int estado, String cuerpo) {
    }

    private static final Pattern NOMBRE = Pattern.compile("<fileName>([^<]+)</fileName>");
    private static final Pattern CONTENIDO = Pattern.compile("<contentFile>([^<]+)</contentFile>");

    private final HttpServer servidor;
    private final LinkedList<Salida> envios = new LinkedList<>();
    private volatile Salida consulta = new Salida(500, falla("soap-env:Client.0100", "Sin respuesta configurada"));
    private volatile Duration demora = Duration.ZERO;
    /** La respuesta inicial (aceptado) se reemplaza con la primera que configure la prueba. */
    private boolean porDefecto;
    private final List<String> pedidos = Collections.synchronizedList(new ArrayList<>());
    private final Map<String, Integer> enviosPorNombre = new ConcurrentHashMap<>();
    private final Map<String, List<byte[]>> xmlPorNombre = new ConcurrentHashMap<>();

    public SunatDePrueba() {
        try {
            servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
        servidor.createContext("/", this::atender);
        servidor.setExecutor(Executors.newCachedThreadPool());
        servidor.start();
        responderCdr("0", "Aceptado por la SUNAT de prueba", List.of());
        porDefecto = true;
    }

    private synchronized void encolar(Salida salida) {
        if (porDefecto) {
            envios.clear();
            porDefecto = false;
        }
        envios.add(salida);
    }

    public URI url() {
        return URI.create("http://127.0.0.1:" + servidor.getAddress().getPort() + "/billService");
    }

    public synchronized void responderCdr(String codigo, String descripcion, List<String> notas) {
        encolar(new Salida(200, "<br:sendBillResponse xmlns:br=\"http://service.sunat.gob.pe\"><applicationResponse>"
                + Base64.getEncoder().encodeToString(zipCdr(codigo, descripcion, notas)) + "</applicationResponse>"
                + "</br:sendBillResponse>"));
    }

    public synchronized void responderFalla(String faultcode, String faultstring) {
        encolar(new Salida(500, falla(faultcode, faultstring)));
    }

    public synchronized void responderTexto(int estadoHttp, String cuerpo) {
        encolar(new Salida(-estadoHttp, cuerpo));
    }

    /** Vuelve a aceptar todo y olvida lo recibido. */
    public synchronized void reiniciar() {
        envios.clear();
        responderCdr("0", "Aceptado por la SUNAT de prueba", List.of());
        porDefecto = true;
        pedidos.clear();
        enviosPorNombre.clear();
        xmlPorNombre.clear();
        demora = Duration.ZERO;
        consulta = new Salida(500, falla("soap-env:Client.0100", "Sin respuesta configurada"));
    }

    public void consultaConCdr(String codigo, String descripcion) {
        consulta = new Salida(200, "<ns:getStatusCdrResponse xmlns:ns=\"http://service.sunat.gob.pe\"><statusCdr>"
                + "<statusCode>0004</statusCode><statusMessage>La constancia existe</statusMessage><content>"
                + Base64.getEncoder().encodeToString(zipCdr(codigo, descripcion, List.of()))
                + "</content></statusCdr></ns:getStatusCdrResponse>");
    }

    public void consultaSinCdr(String codigo, String mensaje) {
        consulta = new Salida(200, "<ns:getStatusCdrResponse xmlns:ns=\"http://service.sunat.gob.pe\"><statusCdr>"
                + "<statusCode>" + codigo + "</statusCode><statusMessage>" + mensaje + "</statusMessage>"
                + "</statusCdr></ns:getStatusCdrResponse>");
    }

    public void demorar(Duration demora) {
        this.demora = demora;
    }

    public List<String> pedidos() {
        return List.copyOf(pedidos);
    }

    public int enviosDe(String nombreZip) {
        return enviosPorNombre.getOrDefault(nombreZip, 0);
    }

    /** Los XML recibidos (descomprimidos) de un archivo, en orden de llegada. */
    public List<byte[]> xmlRecibidos(String nombreZip) {
        return List.copyOf(xmlPorNombre.getOrDefault(nombreZip, List.of()));
    }

    @Override
    public void close() {
        servidor.stop(0);
    }

    private void atender(HttpExchange pedido) throws IOException {
        String cuerpo = new String(pedido.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        pedidos.add(cuerpo);
        Salida salida;
        if (cuerpo.contains("getStatusCdr")) {
            salida = consulta;
        } else {
            Matcher nombre = NOMBRE.matcher(cuerpo);
            Matcher contenido = CONTENIDO.matcher(cuerpo);
            if (nombre.find() && contenido.find()) {
                enviosPorNombre.merge(nombre.group(1), 1, Integer::sum);
                xmlPorNombre.computeIfAbsent(nombre.group(1), k -> Collections.synchronizedList(new ArrayList<>()))
                        .add(unzip(Base64.getDecoder().decode(contenido.group(1))));
            }
            synchronized (this) {
                salida = envios.size() > 1 ? envios.poll() : envios.peek();
            }
        }
        try {
            Thread.sleep(demora.toMillis());
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
        }
        boolean texto = salida.estado() < 0;
        byte[] bytes = (texto ? salida.cuerpo() : sobre(salida.cuerpo())).getBytes(StandardCharsets.UTF_8);
        pedido.getResponseHeaders().add("Content-Type", texto ? "text/html" : "text/xml; charset=utf-8");
        pedido.sendResponseHeaders(Math.abs(salida.estado()), bytes.length);
        pedido.getResponseBody().write(bytes);
        pedido.close();
    }

    private static String sobre(String cuerpo) {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?><soap-env:Envelope "
                + "xmlns:soap-env=\"http://schemas.xmlsoap.org/soap/envelope/\"><soap-env:Body>" + cuerpo
                + "</soap-env:Body></soap-env:Envelope>";
    }

    private static String falla(String faultcode, String faultstring) {
        return "<soap-env:Fault><faultcode>" + faultcode + "</faultcode><faultstring>" + faultstring
                + "</faultstring></soap-env:Fault>";
    }

    static byte[] zipCdr(String codigo, String descripcion, List<String> notas) {
        StringBuilder xml = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?><ar:ApplicationResponse "
                + "xmlns:ar=\"urn:oasis:names:specification:ubl:schema:xsd:ApplicationResponse-2\" "
                + "xmlns:cac=\"urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2\" "
                + "xmlns:cbc=\"urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2\">");
        notas.forEach(n -> xml.append("<cbc:Note>").append(n).append("</cbc:Note>"));
        xml.append("<cac:DocumentResponse><cac:Response><cbc:ReferenceID>B001-4</cbc:ReferenceID><cbc:ResponseCode>")
                .append(codigo).append("</cbc:ResponseCode><cbc:Description>").append(descripcion)
                .append("</cbc:Description></cac:Response></cac:DocumentResponse></ar:ApplicationResponse>");
        try {
            ByteArrayOutputStream salida = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(salida)) {
                zip.putNextEntry(new ZipEntry("R-respuesta.xml"));
                zip.write(xml.toString().getBytes(StandardCharsets.UTF_8));
            }
            return salida.toByteArray();
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }

    static byte[] unzip(byte[] zip) {
        try (ZipInputStream entrada = new ZipInputStream(new ByteArrayInputStream(zip))) {
            return entrada.getNextEntry() == null ? new byte[0] : entrada.readAllBytes();
        } catch (IOException error) {
            throw new IllegalStateException(error);
        }
    }
}
