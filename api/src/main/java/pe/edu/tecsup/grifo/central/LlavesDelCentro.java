package pe.edu.tecsup.grifo.central;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSelector;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.JWSVerificationKeySelector;
import com.nimbusds.jose.proc.SecurityContext;
import com.nimbusds.jwt.proc.DefaultJWTProcessor;
import java.time.Duration;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestClient;

/**
 * La llave pública de ms-central (su JWKS), guardada en la celda.
 * <ul>
 * <li>Se vuelve a pedir cada 10 minutos; si el centro no responde, <b>siguen valiendo las que ya se conocían</b>: el
 * dueño puede seguir entrando a la sede con el centro caído.</li>
 * <li>Entre dos descargas (salgan bien o mal) pasan al menos 30 s: un token con una llave desconocida —también uno
 * falso de cualquiera— no hace llamar al centro en cada petición.</li>
 * <li>Tiempos cortos (2 s para conectar, 5 s para leer). Sin ninguna llave, el token simplemente no es válido (401).</li>
 * </ul>
 */
final class LlavesDelCentro implements JWKSource<SecurityContext> {

    private static final Logger log = LoggerFactory.getLogger(LlavesDelCentro.class);

    private final RestClient cliente;
    private final String url;
    private final long caducidadNanos;
    private final long entreDescargasNanos;
    private volatile JWKSet llaves;
    private volatile long descargadasEn;
    private volatile long ultimoIntento;
    private boolean intentado;

    private LlavesDelCentro(String url, Duration caducidad, Duration entreDescargas) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(2));
        fabrica.setReadTimeout(Duration.ofSeconds(5));
        this.cliente = RestClient.builder().requestFactory(fabrica).build();
        this.url = url;
        this.caducidadNanos = caducidad.toNanos();
        this.entreDescargasNanos = entreDescargas.toNanos();
    }

    static JwtDecoder decodificador(String jwksUrl) {
        return decodificador(jwksUrl, Duration.ofMinutes(10), Duration.ofSeconds(30));
    }

    /** Solo RS256 y solo con las llaves del centro. La firma y el vencimiento los comprueba el decodificador. */
    static JwtDecoder decodificador(String jwksUrl, Duration caducidad, Duration entreDescargas) {
        DefaultJWTProcessor<SecurityContext> procesador = new DefaultJWTProcessor<>();
        procesador.setJWSKeySelector(new JWSVerificationKeySelector<>(JWSAlgorithm.RS256,
                new LlavesDelCentro(jwksUrl, caducidad, entreDescargas)));
        procesador.setJWTClaimsSetVerifier((claims, contexto) -> { });   // los valida Spring (vencimiento) y TokensDelCentro
        return new NimbusJwtDecoder(procesador);
    }

    @Override
    public List<JWK> get(JWKSelector selector, SecurityContext contexto) {
        JWKSet actuales = llaves;
        if (actuales == null || System.nanoTime() - descargadasEn > caducidadNanos) {
            actuales = descargar();
        }
        List<JWK> encontradas = actuales == null ? List.of() : selector.select(actuales);
        if (encontradas.isEmpty() && actuales != null) {
            // puede ser una llave nueva del centro: se vuelve a pedir, pero no más de una vez cada 30 s
            JWKSet nuevas = descargar();
            encontradas = nuevas == null ? List.of() : selector.select(nuevas);
        }
        return encontradas;
    }

    /** Descarga si ya pasó el mínimo desde el último intento; si no, o si falla, devuelve las que hay (o null). */
    private synchronized JWKSet descargar() {
        long ahora = System.nanoTime();
        if (intentado && ahora - ultimoIntento < entreDescargasNanos) {
            return llaves;
        }
        intentado = true;
        ultimoIntento = ahora;
        try {
            String cuerpo = cliente.get().uri(url).retrieve().body(String.class);
            llaves = JWKSet.parse(cuerpo == null ? "" : cuerpo);
            descargadasEn = System.nanoTime();
        } catch (Exception e) {
            log.warn("No se pudo descargar la llave pública del centro ({}); {}", e.getMessage(),
                    llaves == null ? "todavía no se conoce ninguna" : "se siguen usando las ya conocidas");
        }
        return llaves;
    }
}
