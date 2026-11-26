package pe.edu.tecsup.grifo.central;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Instant;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Un ms-central de mentira: firma tokens como el real (RS256, emisor grifo-central) con una llave propia de la prueba,
 * y reemplaza al verificador que descargaría la JWKS del centro.
 */
@TestConfiguration
public class CentroDePrueba {

    private static final RSAKey LLAVE = generar("centro");
    private static final RSAKey OTRA = generar("intruso");

    private static RSAKey generar(String kid) {
        try {
            return new RSAKeyGenerator(2048).keyID(kid).generate();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    @Bean
    @Primary
    TokensDelCentro tokensDelCentroDePrueba() throws JOSEException {
        return new TokensDelCentro(NimbusJwtDecoder.withPublicKey(LLAVE.toRSAPublicKey())
                .signatureAlgorithm(SignatureAlgorithm.RS256).build());
    }

    public static String token(String username, String rol) {
        return firmar(LLAVE, "grifo-central", username, rol, Instant.now().plusSeconds(600));
    }

    public static String vencido(String username) {
        return firmar(LLAVE, "grifo-central", username, "DUENO", Instant.now().minusSeconds(120));
    }

    /** Dice ser del centro, pero lo firmó otra llave. */
    public static String falsificado(String username) {
        return firmar(OTRA, "grifo-central", username, "DUENO", Instant.now().plusSeconds(600));
    }

    private static String firmar(RSAKey llave, String emisor, String username, String rol, Instant vence) {
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(emisor).subject(username).issuedAt(vence.minusSeconds(900))
                .expiresAt(vence).claim("rol", rol).claim("did", 1)
                // claims de una sesión de terminal que el centro nunca pone: la celda no debe creérselos
                .claim("tid", 999).claim("sid", 999).claim("uid", 1).build();
        JwsHeader cabecera = JwsHeader.with(SignatureAlgorithm.RS256).keyId(llave.getKeyID()).build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(llave)))
                .encode(JwtEncoderParameters.from(cabecera, claims)).getTokenValue();
    }
}
