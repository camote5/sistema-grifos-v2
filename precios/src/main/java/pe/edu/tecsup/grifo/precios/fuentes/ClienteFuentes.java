package pe.edu.tecsup.grifo.precios.fuentes;

import java.time.Duration;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/**
 * Cliente HTTP para las fuentes públicas. Nunca se usa en una venta: una fuente lenta o caída solo retrasa
 * un recolector. El User-Agent identifica al servicio ante las fuentes.
 */
public class ClienteFuentes {

    public static final String USER_AGENT = "grifo-precios/1.0";

    private final RestClient cliente;

    /** Para pruebas y para quien ya configuró el constructor (por ejemplo, con un servidor falso). */
    public ClienteFuentes(RestClient.Builder constructor) {
        this.cliente = constructor.defaultHeader("User-Agent", USER_AGENT).build();
    }

    /** El cliente real: conexión 5 s y lectura 20 s. */
    public static ClienteFuentes conTiempos(Duration conexion, Duration lectura) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(conexion);
        fabrica.setReadTimeout(lectura);
        return new ClienteFuentes(RestClient.builder().requestFactory(fabrica));
    }

    public String texto(String url) {
        return cliente.get().uri(url).retrieve().body(String.class);
    }

    public byte[] bytes(String url) {
        return cliente.get().uri(url).retrieve().body(byte[].class);
    }

    /** Para quien necesita cabeceras propias (por ejemplo, la clave de OilPriceAPI). */
    public RestClient cliente() {
        return cliente;
    }
}
