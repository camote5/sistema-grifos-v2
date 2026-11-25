package pe.edu.tecsup.grifo.precios.comun;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * M9 e I8: el decodificador REAL (el de producción, no la copia de TokensDePrueba) contra un JWKS servido por un
 * servidor HTTP local: valida firma y emisor, tiene tiempos de espera y sigue aceptando los tokens si el JWKS deja de
 * responder (la API cae un rato).
 */
class DecodificadorDeTokensTest {

    RSAKey llave;
    HttpServer servidor;
    AtomicInteger descargas = new AtomicInteger();
    volatile long demoraMs = 0;

    @BeforeEach
    void servirElJwks() throws Exception {
        llave = new RSAKeyGenerator(2048).keyID("k1").generate();
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/api/v1/auth/jwks", intercambio -> {
            descargas.incrementAndGet();
            try {
                Thread.sleep(demoraMs);
                byte[] cuerpo = new JWKSet(llave.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
                intercambio.getResponseHeaders().add("Content-Type", "application/json");
                intercambio.sendResponseHeaders(200, cuerpo.length);
                intercambio.getResponseBody().write(cuerpo);
            } catch (Exception e) {
                // el cliente se cansó de esperar
            } finally {
                intercambio.close();
            }
        });
        servidor.start();
    }

    @AfterEach
    void apagar() {
        servidor.stop(0);
    }

    private String url() {
        return "http://127.0.0.1:" + servidor.getAddress().getPort() + "/api/v1/auth/jwks";
    }

    private String token(String emisor, RSAKey firma) {
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(emisor).subject("dueno").issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600)).claim("rol", "DUENO").build();
        JwsHeader cabecera = JwsHeader.with(SignatureAlgorithm.RS256).keyId(firma.getKeyID()).build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(firma)))
                .encode(JwtEncoderParameters.from(cabecera, claims)).getTokenValue();
    }

    @Test
    void valida_firma_y_emisor_con_el_jwks_de_la_api() {
        JwtDecoder decoder = DecodificadorDeTokens.crear(url());
        assertThat(decoder.decode(token("grifo-api", llave)).getClaimAsString("rol")).isEqualTo("DUENO");
        assertThatThrownBy(() -> decoder.decode(token("otro-emisor", llave))).isInstanceOf(JwtException.class);
    }

    @Test
    void un_token_firmado_con_otra_llave_no_vale() throws Exception {
        RSAKey ajena = new RSAKeyGenerator(2048).keyID("k1").generate();
        JwtDecoder decoder = DecodificadorDeTokens.crear(url());
        assertThatThrownBy(() -> decoder.decode(token("grifo-api", ajena))).isInstanceOf(JwtException.class);
    }

    @Test
    void con_la_api_caida_sigue_aceptando_los_tokens_cuyas_llaves_ya_conoce() {
        JwtDecoder decoder = DecodificadorDeTokens.crear(url());
        String token = token("grifo-api", llave);
        decoder.decode(token);   // baja el JWKS
        servidor.stop(0);        // la API deja de responder
        assertThat(decoder.decode(token).getClaimAsString("rol")).isEqualTo("DUENO");
        assertThat(decoder.decode(token("grifo-api", llave)).getClaimAsString("rol")).isEqualTo("DUENO");
    }

    @Test
    void un_jwks_que_no_responde_no_cuelga_la_peticion() {
        demoraMs = 3000;
        JwtDecoder decoder = DecodificadorDeTokens.crear(url(), Duration.ofMillis(300), Duration.ofMillis(500));
        long t0 = System.nanoTime();
        assertThatThrownBy(() -> decoder.decode(token("grifo-api", llave))).isInstanceOf(JwtException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - t0)).isLessThan(Duration.ofMillis(2500));
    }
}
