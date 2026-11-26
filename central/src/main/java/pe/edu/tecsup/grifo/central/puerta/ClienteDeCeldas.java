package pe.edu.tecsup.grifo.central.puerta;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.central.sede.Sede;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cliente de las API de las sedes, para la puerta del dueño. Es la ÚNICA parte del centro que llama a una celda, y
 * solo para lo que el dueño pide ver o hacer en ese momento, con SU token (la celda decide qué le deja ver). Nada del
 * funcionamiento de una sede depende de estas llamadas. Tiempos cortos: 1 s para conectar y 4 s para leer; una sede
 * que no responde no detiene a las demás.
 */
@Component
public class ClienteDeCeldas {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).build();

    private final RestClient.Builder constructor;
    private final Map<String, String> internas;
    private volatile RestClient cliente;

    /** {@code celdas}: «E01=http://api-e01:8081,E02=…», la dirección interna de cada sede. Sin ella, su URL pública. */
    public ClienteDeCeldas(@Value("${grifo.central.celdas:}") String celdas) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(1));
        fabrica.setReadTimeout(Duration.ofSeconds(4));
        this.constructor = RestClient.builder().requestFactory(fabrica);
        this.internas = new LinkedHashMap<>();
        for (String par : celdas.split(",")) {
            int igual = par.indexOf('=');
            if (igual > 0 && igual < par.length() - 1) {
                internas.put(par.substring(0, igual).strip().toUpperCase(Locale.ROOT),
                        par.substring(igual + 1).strip().replaceAll("/+$", ""));
            }
        }
        this.cliente = constructor.build();
    }

    /** Para las pruebas: enlazar un servidor falso al constructor y volver a armar el cliente. */
    public RestClient.Builder constructor() {
        return constructor;
    }

    public void reconstruir() {
        this.cliente = constructor.build();
    }

    /** La dirección de la API de esa sede, o null si el centro no sabe por dónde llegar a ella. */
    public String direccion(Sede sede) {
        String interna = internas.get(sede.getCodigo());
        if (interna != null) {
            return interna;
        }
        String publica = sede.getUrlPublica();
        return publica == null || publica.isBlank() ? null : publica.strip().replaceAll("/+$", "");
    }

    /** GET a la API de la sede con el token de quien pide. Lanza RestClientException (o IllegalState sin dirección). */
    public JsonNode get(Sede sede, String ruta, String autorizacion) {
        return leer(cliente.get().uri(base(sede) + ruta).header("Authorization", autorizacion).retrieve().body(String.class));
    }

    public JsonNode post(Sede sede, String ruta, String autorizacion, JsonNode cuerpo) {
        return leer(cliente.post().uri(base(sede) + ruta).header("Authorization", autorizacion)
                .contentType(MediaType.APPLICATION_JSON).body(cuerpo.toString()).retrieve().body(String.class));
    }

    /** Los montos se leen como BigDecimal, nunca como double: pasan a la app con todos sus decimales. */
    private static JsonNode leer(String cuerpo) {
        return cuerpo == null || cuerpo.isBlank() ? JSON.nullNode() : JSON.readTree(cuerpo);
    }

    private String base(Sede sede) {
        String direccion = direccion(sede);
        if (direccion == null) {
            throw new IllegalStateException("El centro no tiene la dirección de la sede " + sede.getCodigo());
        }
        return direccion;
    }
}
