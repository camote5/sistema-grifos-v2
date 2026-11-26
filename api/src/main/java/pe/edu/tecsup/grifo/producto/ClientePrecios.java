package pe.edu.tecsup.grifo.producto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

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

    @Autowired
    public ClientePrecios(@Value("${grifo.precios.url:}") String url,
            @Value("${grifo.precios.clave-servicio:}") String clave) {
        this(RestClient.builder().requestFactory(conTiempos()), url, clave);
    }

    /** Para pruebas, con un servidor falso ya enlazado al constructor. */
    public ClientePrecios(RestClient.Builder constructor, String url, String clave) {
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

    /** Los precios con versión mayor que {@code desdeVersion}, en orden de versión. */
    public RespuestaPrecios vigentes(long desdeVersion) {
        return cliente.get().uri(url + "/api/v1/precios/vigentes?desdeVersion=" + desdeVersion)
                .header("X-Grifo-Servicio", clave).retrieve().body(RespuestaPrecios.class);
    }
}
