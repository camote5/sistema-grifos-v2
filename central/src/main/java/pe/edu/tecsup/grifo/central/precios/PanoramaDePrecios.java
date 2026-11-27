package pe.edu.tecsup.grifo.central.precios;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import pe.edu.tecsup.grifo.central.comun.Fechas;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * El panorama de precios para la app del dueño (docs/v2/backend.md 4.17 y 4.23): lo que calcula ms-precios, de solo
 * lectura. Caché de 60 s; si ms-precios falla, el último bueno de menos de 10 minutos con {@code desactualizado=true};
 * si no hay, {@code disponible=false} con listas vacías. Nunca lanza: el dueño no ve un error por esto. Lo que
 * ms-precios envíe y el centro no conozca pasa tal cual.
 */
@Service
public class PanoramaDePrecios {

    private static final Logger log = LoggerFactory.getLogger(PanoramaDePrecios.class);
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    static final Duration VIGENCIA_DE_LA_CACHE = Duration.ofSeconds(60);
    static final Duration MAXIMO_DEL_ULTIMO_BUENO = Duration.ofMinutes(10);

    private final ClienteDePrecios cliente;
    private final Duration espera;
    private final ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor();
    private Clock reloj = Clock.systemUTC();
    private ObjectNode ultimo;
    private Instant ultimoEn;

    public PanoramaDePrecios(ClienteDePrecios cliente,
            @Value("${grifo.central.precios.espera:5s}") Duration espera) {
        this.cliente = cliente;
        this.espera = espera;
    }

    /** Para las pruebas. */
    public void usarReloj(Clock reloj) {
        this.reloj = reloj;
    }

    /** Para las pruebas: vacía la caché. */
    public synchronized void olvidar() {
        ultimo = null;
        ultimoEn = null;
    }

    public synchronized ObjectNode consultar() {
        if (!cliente.configurado()) {
            return noDisponible(ahora());
        }
        Instant ahora = reloj.instant();
        if (ultimo != null && Duration.between(ultimoEn, ahora).compareTo(VIGENCIA_DE_LA_CACHE) < 0) {
            return respuesta(ultimo, ultimoEn, false);
        }
        JsonNode nuevo = pedir();
        if (nuevo instanceof ObjectNode objeto) {
            ultimo = objeto;
            ultimoEn = ahora;
            return respuesta(objeto, ahora, false);
        }
        if (ultimo != null && Duration.between(ultimoEn, ahora).compareTo(MAXIMO_DEL_ULTIMO_BUENO) < 0) {
            return respuesta(ultimo, ultimoEn, true);
        }
        return noDisponible(ahora());
    }

    /** Pide a ms-precios con un límite total de tiempo; cualquier falla (o un cuerpo vacío o ilegible) es {@code null}. */
    private JsonNode pedir() {
        Future<JsonNode> pedido = hilos.submit(cliente::panorama);
        try {
            return pedido.get(espera.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            pedido.cancel(true);
        } catch (Exception e) {
            pedido.cancel(true);
            log.warn("No se pudo leer el panorama de ms-precios: {}", e.toString());
        }
        return null;
    }

    private ObjectNode respuesta(ObjectNode panorama, Instant consultadoEn, boolean desactualizado) {
        ObjectNode salida = JSON.objectNode();
        salida.put("disponible", true);
        salida.put("consultadoEn", Fechas.enLima(OffsetDateTime.ofInstant(consultadoEn, Fechas.ZONA)).toString());
        salida.put("desactualizado", desactualizado);
        panorama.properties().forEach(campo -> {
            if (!salida.has(campo.getKey())) {
                salida.set(campo.getKey(), campo.getValue());
            }
        });
        return salida;
    }

    private ObjectNode noDisponible(OffsetDateTime ahora) {
        ObjectNode salida = JSON.objectNode();
        salida.put("disponible", false);
        salida.put("consultadoEn", ahora.toString());
        salida.put("desactualizado", false);
        salida.putNull("generadoEn");
        salida.putArray("senales");
        salida.putNull("pronostico");
        salida.putArray("alertas");
        return salida;
    }

    private OffsetDateTime ahora() {
        return OffsetDateTime.ofInstant(reloj.instant(), Fechas.ZONA);
    }
}
