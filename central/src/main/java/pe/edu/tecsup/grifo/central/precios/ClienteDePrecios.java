package pe.edu.tecsup.grifo.central.precios;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.central.comun.CircuitoAbiertoException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cliente de ms-precios, solo para leer su panorama (GET /api/v1/interno/panorama) con la clave de servicio. No reenvía
 * el token del dueño. Tiempos cortos; el límite total lo pone {@link PanoramaDePrecios}.
 */
@Component
public class ClienteDePrecios {

    static final String CABECERA = "X-Grifo-Servicio";
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    private final RestClient.Builder constructor;
    private final String url;
    private final String clave;
    private volatile RestClient cliente;

    public ClienteDePrecios(@Value("${grifo.central.precios.url:}") String url,
            @Value("${grifo.central.precios.clave-servicio:}") String clave) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(1));
        fabrica.setReadTimeout(Duration.ofSeconds(4));
        this.constructor = RestClient.builder().requestFactory(fabrica);
        this.url = url == null ? "" : url.strip().replaceAll("/+$", "");
        this.clave = clave == null ? "" : clave;
        this.cliente = constructor.build();
    }

    /** Para las pruebas: enlazar un servidor falso al constructor y volver a armar el cliente. */
    public RestClient.Builder constructor() {
        return constructor;
    }

    public void reconstruir() {
        this.cliente = constructor.build();
    }

    public boolean configurado() {
        return !url.isEmpty();
    }

    /**
     * El cuerpo del panorama, o {@code null} si la respuesta viene vacía (204) o no es un objeto JSON. Una falla de
     * red o un estado de error lanza la excepción de Spring. Los decimales se leen como BigDecimal, nunca double.
     */
    @CircuitBreaker(name = "precios", fallbackMethod = "sinMsPrecios")
    public JsonNode panorama() {
        String cuerpo = cliente.get().uri(url + "/api/v1/interno/panorama").header(CABECERA, clave).retrieve()
                .body(String.class);
        if (cuerpo == null || cuerpo.isBlank()) {
            return null;
        }
        JsonNode nodo = JSON.readTree(cuerpo);
        return nodo.isObject() ? nodo : null;
    }

    /**
     * Fallback del cortacircuito «precios» abierto (docs/v2/backend.md 4.25): no se llama a ms-precios y el panorama
     * responde con su respaldo de siempre (el último bueno o «no disponible»). Solo ese caso: un error de ms-precios
     * sale tal cual.
     */
    @SuppressWarnings("unused")
    private JsonNode sinMsPrecios(CallNotPermittedException abierto) {
        throw new CircuitoAbiertoException("ms-precios");
    }
}
