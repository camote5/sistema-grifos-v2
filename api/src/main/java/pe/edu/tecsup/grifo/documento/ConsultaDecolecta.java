package pe.edu.tecsup.grifo.documento;

import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.function.Function;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adaptador de Decolecta (antes apis.net.pe): GET /v1/reniec/dni y /v1/sunat/ruc con el token en
 * Authorization. Se activa con grifo.documentos.proveedor=decolecta y GRIFO_DOCUMENTOS_TOKEN.
 *
 * Su documentación no dice cómo responde a un documento inexistente: 404, 400 y 422 con un número
 * de formato válido se toman como NO_EXISTE. Un token rechazado o el cupo agotado se registran en
 * el log y cuentan como ERROR_TEMPORAL para no frenar la venta.
 *
 * Cortacircuito «decolecta» (docs/v2/backend.md 4.25): con el proveedor caído (sin respuesta o 5xx) deja de
 * consultarlo y responde el error temporal en el acto. Va a mano y no con la anotación porque la llamada es interna
 * de esta clase. Un documento inexistente, un token rechazado o el cupo agotado no cuentan: el proveedor respondió.
 */
@Component
@ConditionalOnProperty(name = "grifo.documentos.proveedor", havingValue = "decolecta")
public class ConsultaDecolecta implements ConsultaDocumento {

    private static final Logger log = LoggerFactory.getLogger(ConsultaDecolecta.class);

    private final ConfiguracionDocumentos config;
    private final JsonMapper json;
    private final HttpClient http;
    private final CircuitBreaker cortacircuito;

    public ConsultaDecolecta(ConfiguracionDocumentos config, JsonMapper json, CircuitBreakerRegistry cortacircuitos) {
        if (config.token() == null || config.token().isBlank()) {
            throw new IllegalStateException("grifo.documentos.proveedor=decolecta necesita GRIFO_DOCUMENTOS_TOKEN");
        }
        this.config = config;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(config.tiempoEspera()).build();
        this.cortacircuito = cortacircuitos.circuitBreaker("decolecta");
    }

    @Override
    public String fuente() {
        return "DECOLECTA";
    }

    @Override
    public Respuesta consultarDni(String dni) {
        return consultar("/v1/reniec/dni?numero=" + dni,
                n -> texto(n, "full_name") == null ? Respuesta.noExiste() : Respuesta.dni(texto(n, "full_name")));
    }

    @Override
    public Respuesta consultarRuc(String ruc) {
        return consultar("/v1/sunat/ruc?numero=" + ruc,
                n -> texto(n, "razon_social") == null ? Respuesta.noExiste()
                        : Respuesta.ruc(texto(n, "razon_social"), texto(n, "direccion"), texto(n, "estado"),
                                texto(n, "condicion")));
    }

    private Respuesta consultar(String ruta, Function<JsonNode, Respuesta> leer) {
        HttpRequest pedido = HttpRequest.newBuilder(URI.create(config.url() + ruta))
                .timeout(config.tiempoEspera())
                .header("Authorization", "Bearer " + config.token())
                .header("Accept", "application/json")
                .GET().build();
        if (!cortacircuito.tryAcquirePermission()) {
            // fallback del cortacircuito abierto: la respuesta de siempre, sin esperar
            return Respuesta.errorTemporal("El proveedor de consultas no respondió");
        }
        long inicio = cortacircuito.getCurrentTimestamp();
        boolean anotado = false;
        try {
            HttpResponse<String> respuesta = http.send(pedido, HttpResponse.BodyHandlers.ofString());
            long duracion = cortacircuito.getCurrentTimestamp() - inicio;
            if (respuesta.statusCode() >= 500) {
                cortacircuito.onError(duracion, cortacircuito.getTimestampUnit(),
                        new IOException("HTTP " + respuesta.statusCode()));
            } else {
                cortacircuito.onSuccess(duracion, cortacircuito.getTimestampUnit());
            }
            anotado = true;
            return switch (respuesta.statusCode()) {
                case 200 -> leer.apply(json.readTree(respuesta.body()));
                case 400, 404, 422 -> Respuesta.noExiste();
                case 401, 403 -> {
                    log.error("Decolecta rechazó el token (HTTP {}): revisa GRIFO_DOCUMENTOS_TOKEN", respuesta.statusCode());
                    yield Respuesta.errorTemporal("El proveedor de consultas rechazó el token");
                }
                case 429 -> {
                    log.warn("Decolecta: se agotó el cupo de consultas");
                    yield Respuesta.errorTemporal("Se agotó el cupo de consultas del proveedor");
                }
                default -> Respuesta.errorTemporal("El proveedor de consultas respondió HTTP " + respuesta.statusCode());
            };
        } catch (IOException | JacksonException e) {
            if (!anotado) {
                cortacircuito.onError(cortacircuito.getCurrentTimestamp() - inicio, cortacircuito.getTimestampUnit(), e);
            }
            log.warn("Decolecta no respondió a tiempo o respondió algo ilegible: {}", e.getMessage());
            return Respuesta.errorTemporal("El proveedor de consultas no respondió");
        } catch (InterruptedException e) {
            cortacircuito.releasePermission();
            Thread.currentThread().interrupt();
            return Respuesta.errorTemporal("Consulta interrumpida");
        }
    }

    /** El campo como texto, sin espacios sobrantes; null si falta, está vacío o es "-". */
    private static String texto(JsonNode nodo, String campo) {
        JsonNode valor = nodo.path(campo);
        if (valor.isMissingNode() || valor.isNull()) {
            return null;
        }
        String limpio = valor.asString().trim().replaceAll("\\s+", " ");
        return limpio.isEmpty() || "-".equals(limpio) ? null : limpio;
    }
}
