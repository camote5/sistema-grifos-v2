package pe.edu.tecsup.grifo.precios.salida;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.RestClient;
import pe.edu.tecsup.grifo.precios.comun.Fechas;

/**
 * Bandeja de salida → API. Un solo aviso por tanda con la mayor versión pendiente: la API pide todo lo nuevo con
 * {@code desdeVersion}. Si la API no responde, cada evento espera {@code min(2^intentos, 300)} s antes del
 * siguiente intento. Nunca lanza: una API caída solo deja los eventos pendientes (la API se pone al día sola).
 *
 * <p>Con varias celdas (docs/v2/backend.md 4.19), {@code grifo.api.url} trae sus URL separadas por coma: se avisa a
 * todas, y que una esté apagada no impide avisar a las demás. La tanda queda enviada cuando todas respondieron; la
 * que no respondió igual se pone al día sola, porque cada celda consulta cada 30 s.
 */
@Component
public class Notificador {

    private static final Logger log = LoggerFactory.getLogger(Notificador.class);
    private static final long ESPERA_MAXIMA = 300;

    private final EventoSalidaRepository eventos;
    private final TransactionTemplate transaccion;
    private final RestClient cliente;
    private final List<String> urlsDelAviso;
    private final String clave;
    private final CircuitBreakerRegistry cortacircuitos;

    @Autowired
    public Notificador(EventoSalidaRepository eventos, PlatformTransactionManager tx,
            @Value("${grifo.api.url:}") String apiUrl,
            @Value("${grifo.precios.clave-servicio:}") String clave, CircuitBreakerRegistry cortacircuitos) {
        this(eventos, tx, RestClient.builder().requestFactory(conTiempos()), apiUrl, clave, cortacircuitos);
    }

    /** Para pruebas, con un servidor falso ya enlazado al constructor. */
    public Notificador(EventoSalidaRepository eventos, PlatformTransactionManager tx, RestClient.Builder constructor,
            String apiUrl, String clave) {
        this(eventos, tx, constructor, apiUrl, clave, CircuitBreakerRegistry.ofDefaults());
    }

    public Notificador(EventoSalidaRepository eventos, PlatformTransactionManager tx, RestClient.Builder constructor,
            String apiUrl, String clave, CircuitBreakerRegistry cortacircuitos) {
        this.cortacircuitos = cortacircuitos;
        this.eventos = eventos;
        this.transaccion = new TransactionTemplate(tx);
        this.cliente = constructor.build();
        this.urlsDelAviso = apiUrl == null ? List.of() : Arrays.stream(apiUrl.split(","))
                .map(String::trim).filter(u -> !u.isEmpty())
                .map(u -> u.replaceAll("/+$", "") + "/api/v1/interno/precios/aviso").toList();
        this.clave = clave;
    }

    private static SimpleClientHttpRequestFactory conTiempos() {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(2));
        fabrica.setReadTimeout(Duration.ofSeconds(5));
        return fabrica;
    }

    /** Devuelve cuántos eventos quedaron enviados (0 si no había, si no hay API configurada o si falló). */
    public int enviarPendientes() {
        if (urlsDelAviso.isEmpty()) {
            return 0;
        }
        try {
            List<EventoSalida> tanda = transaccion.execute(s -> eventos.pendientes(Fechas.ahora()));
            if (tanda == null || tanda.isEmpty()) {
                return 0;
            }
            long mayor = tanda.stream().mapToLong(EventoSalida::getVersion).max().orElseThrow();
            boolean todasRecibieron = true;
            for (String url : urlsDelAviso) {
                try {
                    // un cortacircuito por sede (docs/v2/backend.md 4.25): a la que está caída se le deja de avisar
                    // hasta que vuelva, sin frenar el aviso a las demás; igual consulta sola cada 30 s
                    cortacircuitos.circuitBreaker(nombreDelCortacircuito(url)).executeRunnable(() -> cliente.post()
                            .uri(url).header("X-Grifo-Servicio", clave).body(Map.of("version", mayor))
                            .retrieve().toBodilessEntity());
                } catch (CallNotPermittedException abierto) {
                    todasRecibieron = false;   // sin repetir el aviso en el log: ya lo dijo al abrirse
                } catch (RuntimeException e) {
                    log.warn("La API no recibió el aviso de la versión {} ({}): {}", mayor, url, e.getMessage());
                    todasRecibieron = false;
                }
            }
            if (!todasRecibieron) {
                registrarFallo(tanda);
                return 0;
            }
            Integer marcados = transaccion.execute(s -> eventos.marcarEnviadosHasta(mayor, Fechas.ahora()));
            return marcados == null ? 0 : marcados;
        } catch (RuntimeException e) {
            log.error("Falló el notificador", e);
            return 0;
        }
    }

    /** «aviso-10.10.50.11:8081»: la sede se reconoce por la dirección de su API. */
    static String nombreDelCortacircuito(String urlDelAviso) {
        String destino = java.net.URI.create(urlDelAviso).getAuthority();
        return "aviso-" + (destino == null ? urlDelAviso : destino);
    }

    private void registrarFallo(List<EventoSalida> tanda) {
        transaccion.executeWithoutResult(s -> {
            for (EventoSalida e : eventos.findAllById(tanda.stream().map(EventoSalida::getId).toList())) {
                long espera = (long) Math.min(Math.pow(2, Math.min(e.getIntentos() + 1, 30)), ESPERA_MAXIMA);
                e.fallo(espera, Fechas.ahora());
            }
        });
    }
}
