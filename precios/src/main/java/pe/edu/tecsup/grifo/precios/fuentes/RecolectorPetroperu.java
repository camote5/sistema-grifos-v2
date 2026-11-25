package pe.edu.tecsup.grifo.precios.fuentes;

import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;
import pe.edu.tecsup.grifo.precios.comun.Fechas;
import pe.edu.tecsup.grifo.precios.lista.ListaIlegibleException;
import pe.edu.tecsup.grifo.precios.lista.ListaLeida;
import pe.edu.tecsup.grifo.precios.lista.LectorListaPetroperu;
import pe.edu.tecsup.grifo.precios.precio.ListaPetroperu;
import pe.edu.tecsup.grifo.precios.precio.ListaPetroperuRepository;
import pe.edu.tecsup.grifo.precios.precio.ValorListaEntidad;
import pe.edu.tecsup.grifo.precios.precio.ValorListaRepository;

/** Detecta la lista de precios más reciente de Petroperú y la guarda una sola vez. */
@Component
public class RecolectorPetroperu {

    private static final Logger log = LoggerFactory.getLogger(RecolectorPetroperu.class);
    private static final Pattern ENLACE = Pattern.compile("/Storage/tbl_listas_de_precio/[^\"]+\\.pdf");

    private final ClienteFuentes cliente;
    private final LectorListaPetroperu lector;
    private final ListaPetroperuRepository listas;
    private final ValorListaRepository valores;
    private final String pagina;

    public RecolectorPetroperu(ClienteFuentes cliente, LectorListaPetroperu lector, ListaPetroperuRepository listas,
            ValorListaRepository valores,
            @Value("${grifo.precios.fuentes.petroperu:https://www.petroperu.com.pe/productos/lista-de-precios-en-nuestras-plantas/}")
            String pagina) {
        this.cliente = cliente;
        this.lector = lector;
        this.listas = listas;
        this.valores = valores;
        this.pagina = pagina;
    }

    /**
     * Página → URL del PDF más reciente (el primer enlace). Si la URL o la huella del PDF ya se procesaron, no
     * hace nada. Nunca lanza por un problema de red: lo registra y responde SIN_CONEXION.
     */
    @Transactional
    public ResultadoRevision revisar() {
        String url;
        try {
            url = urlDelPdfMasReciente(cliente.texto(pagina));
        } catch (RestClientException e) {
            log.warn("No se pudo leer la página de listas de Petroperú: {}", e.getMessage());
            return new ResultadoRevision(Revision.SIN_CONEXION, null);
        }
        if (url == null) {
            log.warn("La página de listas de Petroperú no trae enlaces a PDF: ¿cambió el formato?");
            return new ResultadoRevision(Revision.ILEGIBLE, null);
        }
        if (listas.existsByUrl(url)) {
            return new ResultadoRevision(Revision.SIN_CAMBIOS, null);
        }
        byte[] pdf;
        try {
            pdf = cliente.bytes(url);
        } catch (RestClientException e) {
            log.warn("No se pudo descargar la lista {}: {}", url, e.getMessage());
            return new ResultadoRevision(Revision.SIN_CONEXION, null);
        }
        if (pdf == null || pdf.length == 0) {
            log.warn("La lista {} llegó vacía", url);
            return new ResultadoRevision(Revision.SIN_CONEXION, null);
        }
        String huella = sha256(pdf);
        if (listas.existsByHuella(huella)) {
            return new ResultadoRevision(Revision.SIN_CAMBIOS, null);
        }
        try {
            ListaLeida leida = lector.leer(pdf);
            ListaPetroperu lista = listas.save(new ListaPetroperu(leida.numero(), url,
                    Fechas.inicioDelDia(leida.vigenteDesde()), huella, ListaPetroperu.LEIDA, Fechas.ahora()));
            valores.saveAll(leida.valores().stream()
                    .map(v -> new ValorListaEntidad(lista.getId(), v.tabla().name(), v.planta(), v.columna(), v.valor()))
                    .toList());
            log.info("Lista {} guardada con {} valores", leida.numero(), leida.valores().size());
            return new ResultadoRevision(Revision.NUEVA, lista.getId());
        } catch (ListaIlegibleException e) {
            log.warn("La lista {} no se pudo leer: {}", url, e.getMessage());
            listas.save(new ListaPetroperu(null, url, null, huella, ListaPetroperu.ILEGIBLE, Fechas.ahora()));
            return new ResultadoRevision(Revision.ILEGIBLE, null);
        }
    }

    private String urlDelPdfMasReciente(String html) {
        if (html == null) {
            return null;
        }
        Matcher m = ENLACE.matcher(html);
        if (!m.find()) {
            return null;
        }
        return URI.create("https://www.petroperu.com.pe").resolve(m.group().replace(" ", "%20")).toString();
    }

    private static String sha256(byte[] datos) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(datos));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
