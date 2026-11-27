package pe.edu.tecsup.grifo.central.precios;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.concurrent.CompletableFuture;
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
 * si no hay, {@code disponible=false} con listas vacías. Una sola petición en curso, fuera del candado, y 20 s sin
 * reintentar tras una falla. Nunca lanza: el dueño no ve un error por esto. Lo que
 * ms-precios envíe y el centro no conozca pasa tal cual.
 */
@Service
public class PanoramaDePrecios {

    private static final Logger log = LoggerFactory.getLogger(PanoramaDePrecios.class);
    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    static final Duration VIGENCIA_DE_LA_CACHE = Duration.ofSeconds(60);
    static final Duration MAXIMO_DEL_ULTIMO_BUENO = Duration.ofMinutes(10);

    /** Lo más que se espera a ms-precios: la app corta a los 15 s y el dueño no debe esperar más de 6. */
    static final Duration ESPERA_MAXIMA = Duration.ofSeconds(6);
    /** Tras una falla no se vuelve a intentar durante este tiempo: no se reintenta en cada petición. */
    static final Duration MEMORIA_DE_LA_FALLA = Duration.ofSeconds(20);

    private final ClienteDePrecios cliente;
    private final Duration espera;
    private final ExecutorService hilos = Executors.newVirtualThreadPerTaskExecutor();
    private final Object candado = new Object();
    private Clock reloj = Clock.systemUTC();
    // todo lo siguiente se toca solo con el candado, que NUNCA se mantiene mientras se espera a ms-precios
    private ObjectNode ultimo;
    private Instant ultimoEn;
    private Instant noReintentarHasta;
    private CompletableFuture<JsonNode> enCurso;

    public PanoramaDePrecios(ClienteDePrecios cliente,
            @Value("${grifo.central.precios.espera:5s}") Duration espera) {
        this.cliente = cliente;
        this.espera = espera.compareTo(ESPERA_MAXIMA) > 0 ? ESPERA_MAXIMA : espera;
    }

    /** La espera efectiva a ms-precios (nunca más de 6 s, aunque se configure más). */
    public Duration espera() {
        return espera;
    }

    /** Para las pruebas. */
    public void usarReloj(Clock reloj) {
        this.reloj = reloj;
    }

    /** Para las pruebas: vacía la caché y la memoria de la falla. */
    public void olvidar() {
        synchronized (candado) {
            ultimo = null;
            ultimoEn = null;
            noReintentarHasta = null;
            enCurso = null;
        }
    }

    /**
     * Una sola petición a ms-precios a la vez, compartida. Quien la inicia la espera (como mucho {@code espera}); si ya
     * hay una en curso, los demás reciben al instante el último bueno (con {@code desactualizado=true}) o, si no hay,
     * esperan la misma petición. Tras una falla, 20 s sin reintentar: se sirve el último bueno o «no disponible».
     */
    public ObjectNode consultar() {
        if (!cliente.configurado()) {
            return noDisponible(ahora());
        }
        CompletableFuture<JsonNode> espero;
        synchronized (candado) {
            Instant ahora = reloj.instant();
            if (ultimo != null && Duration.between(ultimoEn, ahora).compareTo(VIGENCIA_DE_LA_CACHE) < 0) {
                return respuesta(ultimo, ultimoEn, false);
            }
            if (noReintentarHasta != null && ahora.isBefore(noReintentarHasta)) {
                return sinDatosNuevos(ahora);
            }
            if (enCurso != null) {
                if (hayUltimoBueno(ahora)) {
                    return respuesta(ultimo, ultimoEn, true);
                }
                espero = enCurso;
            } else {
                espero = iniciar();
            }
        }
        try {
            espero.get(espera.toMillis() + 500, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            // la petición ya anotó su falla; aquí solo se responde con lo que haya
        }
        synchronized (candado) {
            Instant ahora = reloj.instant();
            if (ultimo != null && Duration.between(ultimoEn, ahora).compareTo(VIGENCIA_DE_LA_CACHE) < 0) {
                return respuesta(ultimo, ultimoEn, false);
            }
            return sinDatosNuevos(ahora);
        }
    }

    /** Con el candado tomado: arranca la petición y anota su resultado al terminar. */
    private CompletableFuture<JsonNode> iniciar() {
        CompletableFuture<JsonNode> pedido = new CompletableFuture<>();
        enCurso = pedido;
        hilos.execute(() -> {
            JsonNode nuevo = pedir();
            synchronized (candado) {
                Instant ahora = reloj.instant();
                if (enCurso == pedido) {
                    if (nuevo instanceof ObjectNode objeto) {
                        ultimo = objeto;
                        ultimoEn = ahora;
                        noReintentarHasta = null;
                    } else {
                        noReintentarHasta = ahora.plus(MEMORIA_DE_LA_FALLA);
                    }
                    enCurso = null;
                }
            }
            pedido.complete(nuevo);
        });
        return pedido;
    }

    private boolean hayUltimoBueno(Instant ahora) {
        return ultimo != null && Duration.between(ultimoEn, ahora).compareTo(MAXIMO_DEL_ULTIMO_BUENO) < 0;
    }

    /** Con el candado tomado: el último bueno de menos de 10 minutos, marcado, o «no disponible». */
    private ObjectNode sinDatosNuevos(Instant ahora) {
        return hayUltimoBueno(ahora) ? respuesta(ultimo, ultimoEn, true) : noDisponible(ahora());
    }

    /** Pide a ms-precios con un límite de tiempo; cualquier falla (o un cuerpo vacío o ilegible) es {@code null}. */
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
