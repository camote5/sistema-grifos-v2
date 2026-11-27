package pe.edu.tecsup.grifo.precios.fuentes;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.function.Supplier;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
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
    private static final Pattern ENLACE = Pattern.compile("/Storage/tbl_listas_de_precio/[^\"'<>]+?\\.pdf");
    private static final String BASE = "https://www.petroperu.com.pe";
    /** Más grande que esto no es una lista de precios (la de COMB-84 pesa 0,8 MB). */
    public static final int MAX_PDF = 20 * 1024 * 1024;

    private final ClienteFuentes cliente;
    private final LectorListaPetroperu lector;
    private final ListaPetroperuRepository listas;
    private final ValorListaRepository valores;
    private final String pagina;
    private final TransactionTemplate transaccion;

    /** Sin transacción propia: guarda dentro de la del llamador (pruebas). */
    public RecolectorPetroperu(ClienteFuentes cliente, LectorListaPetroperu lector, ListaPetroperuRepository listas,
            ValorListaRepository valores, String pagina) {
        this(cliente, lector, listas, valores, pagina, null);
    }

    /** La descarga y la lectura del PDF van fuera de la transacción: no retienen una conexión de la base. */
    @Autowired
    public RecolectorPetroperu(ClienteFuentes cliente, LectorListaPetroperu lector, ListaPetroperuRepository listas,
            ValorListaRepository valores,
            @Value("${grifo.precios.fuentes.petroperu:https://www.petroperu.com.pe/productos/lista-de-precios-en-nuestras-plantas/}")
            String pagina, PlatformTransactionManager gestor) {
        this.cliente = cliente;
        this.lector = lector;
        this.listas = listas;
        this.valores = valores;
        this.pagina = pagina;
        this.transaccion = gestor == null ? null : new TransactionTemplate(gestor);
    }

    /**
     * Página → URL del PDF más reciente (el primer enlace). Una lista ya LEIDA no se procesa otra vez; una ILEGIBLE
     * se vuelve a intentar en cada revisión (el PDF pudo corregirse o el lector mejorar). Una respuesta que no es un
     * PDF no se guarda. Nunca lanza por un problema de red: lo registra y responde SIN_CONEXION.
     */
    public ResultadoRevision revisar() {
        String url;
        try {
            url = urlDelPdfMasReciente(cliente.texto(pagina));
        } catch (RestClientException e) {
            log.warn("No se pudo leer la página de listas de Petroperú: {}", e.getMessage());
            return new ResultadoRevision(Revision.SIN_CONEXION, null);
        }
        if (url == null) {
            log.warn("La página de listas de Petroperú no trae un enlace a PDF válido: ¿cambió el formato?");
            return new ResultadoRevision(Revision.ILEGIBLE, null);
        }
        Optional<ListaPetroperu> porUrl = listas.findByUrl(url);
        if (porUrl.isPresent() && ListaPetroperu.LEIDA.equals(porUrl.get().getEstado())) {
            return new ResultadoRevision(Revision.SIN_CAMBIOS, null);
        }
        byte[] pdf;
        try {
            pdf = cliente.bytes(url, MAX_PDF);
        } catch (RestClientException e) {
            log.warn("No se pudo descargar la lista {}: {}", url, e.getMessage());
            return new ResultadoRevision(Revision.SIN_CONEXION, null);
        }
        if (!esPdf(pdf)) {
            log.warn("La respuesta de {} no es un PDF ({} bytes): se reintenta en la próxima revisión", url,
                    pdf == null ? 0 : pdf.length);
            return new ResultadoRevision(Revision.SIN_CONEXION, null);
        }
        String huella = sha256(pdf);
        // Solo una lista LEIDA con la misma huella es «sin cambios». Una fila ILEGIBLE con ese PDF (que apareció con
        // otra URL) se adopta y se vuelve a intentar leer: puede que el lector ya sepa con ese diseño (m7).
        Optional<ListaPetroperu> conLaHuella = listas.findByHuella(huella)
                .filter(o -> porUrl.isEmpty() || !o.getId().equals(porUrl.get().getId()));
        if (conLaHuella.isPresent() && (ListaPetroperu.LEIDA.equals(conLaHuella.get().getEstado())
                || porUrl.isPresent())) {
            return new ResultadoRevision(Revision.SIN_CAMBIOS, null);
        }
        final Optional<ListaPetroperu> existente = conLaHuella.isPresent() ? conLaHuella : porUrl;
        conLaHuella.ifPresent(adoptada -> adoptada.usarUrl(url));
        ListaLeida leida = null;
        try {
            leida = lector.leer(pdf);
        } catch (ListaIlegibleException e) {
            log.warn("La lista {} no se pudo leer: {}", url, e.getMessage());
        }
        final ListaLeida resultado = leida;
        return enTransaccion(() -> guardar(url, huella, existente, resultado));
    }

    private ResultadoRevision guardar(String url, String huella, Optional<ListaPetroperu> existente, ListaLeida leida) {
        OffsetDateTime ahora = Fechas.ahora();
        if (leida == null) {
            ListaPetroperu guardada;
            if (existente.isPresent()) {
                existente.get().sigueIlegible(huella, ahora);
                guardada = listas.save(existente.get());
            } else {
                guardada = listas.save(new ListaPetroperu(null, url, null, huella, ListaPetroperu.ILEGIBLE, ahora));
            }
            return new ResultadoRevision(Revision.ILEGIBLE, guardada.getId());
        }
        OffsetDateTime vigencia = Fechas.inicioDelDia(leida.vigenteDesde());
        ListaPetroperu lista;
        if (existente.isPresent()) {
            lista = existente.get();
            lista.marcarLeida(leida.numero(), vigencia, huella, ahora);
        } else {
            lista = new ListaPetroperu(leida.numero(), url, vigencia, huella, ListaPetroperu.LEIDA, ahora);
        }
        lista = listas.save(lista);
        Long id = lista.getId();
        valores.saveAll(leida.valores().stream()
                .map(v -> new ValorListaEntidad(id, v.tabla().name(), v.planta(), v.columna(), v.valor()))
                .toList());
        log.info("Lista {} guardada con {} valores", leida.numero(), leida.valores().size());
        return new ResultadoRevision(Revision.NUEVA, id);
    }

    private <T> T enTransaccion(Supplier<T> trabajo) {
        return transaccion == null ? trabajo.get() : transaccion.execute(estado -> trabajo.get());
    }

    private static boolean esPdf(byte[] datos) {
        if (datos == null || datos.length < 5) {
            return false;
        }
        String cabecera = new String(datos, 0, Math.min(datos.length, 1024), StandardCharsets.ISO_8859_1);
        return cabecera.contains("%PDF-");
    }

    private String urlDelPdfMasReciente(String html) {
        if (html == null) {
            return null;
        }
        Matcher m = ENLACE.matcher(html);
        if (!m.find()) {
            return null;
        }
        try {
            return URI.create(BASE).resolve(URI.create(m.group().replace(" ", "%20"))).toString();
        } catch (IllegalArgumentException e) {
            log.warn("El enlace de la lista no es una dirección válida: {}", m.group());
            return null;
        }
    }

    private static String sha256(byte[] datos) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(datos));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
