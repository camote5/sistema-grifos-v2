package pe.edu.tecsup.grifo.central;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.comun.CircuitoAbiertoException;
import pe.edu.tecsup.grifo.estacion.ModoCelda;

/**
 * Cliente de ms-central (docs/v2/backend.md 4.20). La celda siempre empieza la conversación: el centro nunca la llama.
 * Tiempos acotados (2 s para conectar, 30 s para leer). Lanza RestClientException ante cualquier falla.
 */
@Component
public class ClienteCentral {

    /** La versión del contrato del latido que esta API habla. Solo crece. */
    public static final int VERSION = 1;

    public record Confirmacion(long orden, String resultado) {
    }

    public record Latido(int version, String versionApi, OffsetDateTime ultimaVentaEn, Integer pendientesDeEnvio,
            boolean bloqueada, Integer numeroSerie, List<Confirmacion> confirmaciones) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Orden(long id, String tipo, String motivo, String creadaPor) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SedeAsignada(String codigo, Integer numeroSerie, Boolean bloqueada) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Respuesta(Integer version, SedeAsignada sede, List<Orden> ordenes) {
        public List<Orden> ordenes() {
            return ordenes == null ? List.of() : ordenes;
        }
    }

    /** Un lote de la bandeja de salida (contrato de eventos versión 1): el estado actual de cada fila que cambió. */
    public record Lote(int version, long lote, List<BandejaDeSalida.Fila> filas) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Recibido(Integer recibidas, Integer ignoradas) {
    }

    private final RestClient cliente;
    private final String url;
    private final String clave;
    private final String sede;

    @Autowired
    public ClienteCentral(@Value("${grifo.central.url:}") String url, @Value("${grifo.central.clave:}") String clave,
            ModoCelda celda) {
        this(RestClient.builder().requestFactory(conTiempos()), url, clave, celda.codigo());
    }

    /** Para pruebas, con un servidor falso ya enlazado al constructor. */
    public ClienteCentral(RestClient.Builder constructor, String url, String clave, String sede) {
        this.cliente = constructor.build();
        this.url = url == null ? "" : url.trim().replaceAll("/+$", "");
        this.clave = clave == null ? "" : clave.trim();
        this.sede = sede == null ? "" : sede.trim();
    }

    private static SimpleClientHttpRequestFactory conTiempos() {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(2));
        // 30 s: un lote de la carga inicial puede tardar; si se cortara antes, el centro lo guardaría igual y la celda
        // lo reenviaría una y otra vez sin avanzar. Corre en segundo plano: nadie espera esta respuesta para vender.
        fabrica.setReadTimeout(Duration.ofSeconds(30));
        return fabrica;
    }

    /** Hay centro, esta API es una celda y tiene su clave: sin alguna de las tres no se intenta nada. */
    public boolean activo() {
        return !url.isEmpty() && !clave.isEmpty() && !sede.isEmpty();
    }

    /** La dirección de ms-central, sin barra final; vacía si no hay. */
    public String url() {
        return url;
    }

    /**
     * Con el centro caído el cortacircuito «centro» (compartido con el latido) se abre y ya no se le llama: lo pendiente
     * se queda en la bandeja. Un 400 del centro no cuenta como caída y llega tal cual (docs/v2/backend.md 4.25).
     */
    @CircuitBreaker(name = "centro", fallbackMethod = "sinCentroAlEnviar")
    public Recibido enviar(Lote lote) {
        return cliente.post().uri(url + "/api/v1/celdas/eventos").header("X-Grifo-Celda", sede)
                .header("X-Grifo-Celda-Clave", clave).contentType(MediaType.APPLICATION_JSON).body(lote)
                .retrieve().body(Recibido.class);
    }

    @CircuitBreaker(name = "centro", fallbackMethod = "sinCentroAlLatir")
    public Respuesta latir(Latido latido) {
        return cliente.post().uri(url + "/api/v1/celdas/latido").header("X-Grifo-Celda", sede)
                .header("X-Grifo-Celda-Clave", clave).contentType(MediaType.APPLICATION_JSON).body(latido)
                .retrieve().body(Respuesta.class);
    }

    /** Fallbacks del cortacircuito abierto. Solo ese caso: lo que el centro responda (4xx, 5xx) o un corte sale tal cual. */
    @SuppressWarnings("unused")
    private Recibido sinCentroAlEnviar(Lote lote, CallNotPermittedException abierto) {
        throw new CircuitoAbiertoException("el centro");
    }

    @SuppressWarnings("unused")
    private Respuesta sinCentroAlLatir(Latido latido, CallNotPermittedException abierto) {
        throw new CircuitoAbiertoException("el centro");
    }
}
