package pe.edu.tecsup.grifo.precios.comun;

import java.time.Duration;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestTemplate;

/**
 * El decodificador de tokens de producción: verifica la firma con el JWKS de quien firma (la API o,
 * con ms-central, el centro) y exige su emisor ({@code grifo-api} por defecto).
 * La descarga del JWKS tiene tiempos de espera (2 s para conectar, 5 s para leer) para que una red cortada no cuelgue la
 * petición del dueño, y las llaves ya conocidas se guardan: con la API caída un rato siguen valiendo los tokens
 * firmados con ellas (solo una llave nueva obliga a volver a descargar).
 */
public final class DecodificadorDeTokens {

    private DecodificadorDeTokens() {
    }

    public static JwtDecoder crear(String jwksUrl) {
        return crear(jwksUrl, Duration.ofSeconds(2), Duration.ofSeconds(5));
    }

    /** Con otro emisor: {@code grifo-central} cuando los tokens del dueño los firma ms-central. */
    public static JwtDecoder crear(String jwksUrl, String emisor) {
        return crear(jwksUrl, Duration.ofSeconds(2), Duration.ofSeconds(5), Duration.ofMinutes(10), emisor);
    }

    public static JwtDecoder crear(String jwksUrl, Duration conexion, Duration lectura) {
        return crear(jwksUrl, conexion, lectura, Duration.ofMinutes(10));
    }

    /** {@code caducidad}: cada cuánto se vuelven a pedir las llaves aunque todo vaya bien (una retirada deja de valer). */
    public static JwtDecoder crear(String jwksUrl, Duration conexion, Duration lectura, Duration caducidad) {
        return crear(jwksUrl, conexion, lectura, caducidad, SeguridadConfig.EMISOR);
    }

    public static JwtDecoder crear(String jwksUrl, Duration conexion, Duration lectura, Duration caducidad,
            String emisor) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(conexion);
        fabrica.setReadTimeout(lectura);
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwksUrl).jwsAlgorithm(SignatureAlgorithm.RS256)
                .restOperations(new RestTemplate(fabrica)).cache(new CacheConCaducidad("jwks", caducidad)).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(emisor)));
        return decoder;
    }
}
