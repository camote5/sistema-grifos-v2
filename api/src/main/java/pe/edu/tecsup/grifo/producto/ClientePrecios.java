package pe.edu.tecsup.grifo.producto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.comun.CircuitoAbiertoException;
import pe.edu.tecsup.grifo.estacion.ModoCelda;

/**
 * Cliente de ms-precios. Solo lo usa el sincronizador, nunca una venta ni una cotización. Tiempos cortos (2 s para
 * conectar, 5 s para leer): un ms-precios lento no retiene hilos. Lanza RestClientException ante cualquier falla.
 */
@Component
public class ClientePrecios {

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PrecioRemoto(String sede, String producto, BigDecimal precio, long version,
            OffsetDateTime vigenteDesde, String origen) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record RespuestaPrecios(long version, List<PrecioRemoto> precios) {
    }

    private final RestClient cliente;
    private final String url;
    private final String clave;
    /** En modo celda, el código de la sede: solo se piden sus precios. Vacío: los de todas (una API con varias). */
    private final String sede;

    @Autowired
    public ClientePrecios(@Value("${grifo.precios.url:}") String url,
            @Value("${grifo.precios.clave-servicio:}") String clave, ModoCelda celda) {
        this(RestClient.builder().requestFactory(conTiempos()), url, clave, celda.codigo());
    }

    /** Para pruebas, con un servidor falso ya enlazado al constructor. */
    public ClientePrecios(RestClient.Builder constructor, String url, String clave) {
        this(constructor, url, clave, "");
    }

    public ClientePrecios(RestClient.Builder constructor, String url, String clave, String sede) {
        this.sede = sede == null ? "" : sede.trim();
        this.cliente = constructor.build();
        this.url = url == null ? "" : url.trim().replaceAll("/+$", "");
        this.clave = clave == null ? "" : clave;
    }

    private static SimpleClientHttpRequestFactory conTiempos() {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(2));
        fabrica.setReadTimeout(Duration.ofSeconds(5));
        return fabrica;
    }

    /** Hay ms-precios configurado y con su clave: sin clave todo pedido daría 401, así que ni se intenta (M7). */
    public boolean activo() {
        return !url.isEmpty() && !clave.isBlank();
    }

    /**
     * Los precios con versión mayor que {@code desdeVersion}, en orden de versión. Con ms-precios caído el cortacircuito
     * «precios» se abre y la llamada ya no se intenta: quien llama sigue con los precios que tiene (4.25).
     */
    @CircuitBreaker(name = "precios", fallbackMethod = "sinMsPrecios")
    public RespuestaPrecios vigentes(long desdeVersion) {
        return cliente.get().uri(url + "/api/v1/precios/vigentes?desdeVersion=" + desdeVersion
                        + (sede.isEmpty() ? "" : "&sede=" + sede))
                .header("X-Grifo-Servicio", clave).retrieve().body(RespuestaPrecios.class);
    }

    /** Fallback del cortacircuito abierto. Solo ese caso: un error de ms-precios (4xx, 5xx, corte) sale tal cual. */
    @SuppressWarnings("unused")
    private RespuestaPrecios sinMsPrecios(long desdeVersion, CallNotPermittedException abierto) {
        throw new CircuitoAbiertoException("ms-precios");
    }
}
