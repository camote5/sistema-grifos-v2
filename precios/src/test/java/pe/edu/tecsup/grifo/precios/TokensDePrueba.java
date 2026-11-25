package pe.edu.tecsup.grifo.precios;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Tokens como los emite la API (RS256, emisor grifo-api, claims rol y uid), firmados con una llave RSA propia de la
 * prueba. Se importa con {@code @Import(TokensDePrueba.class)}: reemplaza al decodificador que lee el JWKS real.
 */
@TestConfiguration
public class TokensDePrueba {

    private static final RSAKey LLAVE = generar();
    private static final NimbusJwtEncoder CODIFICADOR = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(LLAVE)));

    private static RSAKey generar() {
        try {
            return new RSAKeyGenerator(2048).keyID("prueba").generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    @Bean
    @Primary
    JwtDecoder decodificadorDePrueba() throws JOSEException {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(LLAVE.toRSAPublicKey())
                .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer("grifo-api")));
        return decoder;
    }

    public static String token(String rol, int usuarioId) {
        return token("grifo-api", rol, usuarioId, Instant.now().plusSeconds(600));
    }

    public static String token(String emisor, String rol, int usuarioId, Instant vence) {
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(emisor).subject("usuario" + usuarioId)
                .issuedAt(vence.minusSeconds(600)).expiresAt(vence).claim("uid", usuarioId).claim("rol", rol)
                .build();
        JwsHeader cabecera = JwsHeader.with(SignatureAlgorithm.RS256).keyId("prueba").build();
        return CODIFICADOR.encode(JwtEncoderParameters.from(cabecera, claims)).getTokenValue();
    }

    public static String dueno() {
        return "Bearer " + token("DUENO", 7);
    }

    public static String admin() {
        return "Bearer " + token("ADMIN", 3);
    }
}
