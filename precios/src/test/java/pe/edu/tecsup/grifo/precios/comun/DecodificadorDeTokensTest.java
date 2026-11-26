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
    void con_el_centro_como_emisor_acepta_sus_tokens_y_ya_no_los_de_una_sede() {
        // desde ms-central (4.20) los tokens del dueño los firma el centro: GRIFO_JWT_EMISOR=grifo-central
        JwtDecoder decoder = DecodificadorDeTokens.crear(url(), "grifo-central");
        assertThat(decoder.decode(token("grifo-central", llave)).getClaimAsString("rol")).isEqualTo("DUENO");
        assertThatThrownBy(() -> decoder.decode(token("grifo-api", llave))).isInstanceOf(JwtException.class);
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

    // ---------- m3: la caché del JWKS caduca y se refresca ----------

    @Test
    void m3_una_llave_retirada_deja_de_valer_cuando_caduca_la_cache() throws Exception {
        JwtDecoder decoder = DecodificadorDeTokens.crear(url(), Duration.ofSeconds(2), Duration.ofSeconds(5),
                Duration.ofMillis(300));
        RSAKey vieja = llave;
        String conLaVieja = token("grifo-api", vieja);
        decoder.decode(conLaVieja);
        // la API retira la llave (p. ej. por compromiso) y publica otra con el MISMO kid
        llave = new RSAKeyGenerator(2048).keyID("k1").generate();
        Thread.sleep(400);
        assertThatThrownBy(() -> decoder.decode(conLaVieja)).isInstanceOf(JwtException.class);
        assertThat(decoder.decode(token("grifo-api", llave)).getClaimAsString("rol")).isEqualTo("DUENO");
    }

    @Test
    void m3_un_kid_desconocido_refresca_las_llaves_sin_esperar_a_que_caduque() throws Exception {
        JwtDecoder decoder = DecodificadorDeTokens.crear(url(), Duration.ofSeconds(2), Duration.ofSeconds(5),
                Duration.ofMinutes(10));
        decoder.decode(token("grifo-api", llave));
        llave = new RSAKeyGenerator(2048).keyID("k2").generate();   // rotación: llave nueva con otro kid
        assertThat(decoder.decode(token("grifo-api", llave)).getClaimAsString("rol")).isEqualTo("DUENO");
    }

    @Test
    void m3_con_la_api_caida_y_la_cache_caducada_se_conservan_las_llaves_conocidas() throws Exception {
        JwtDecoder decoder = DecodificadorDeTokens.crear(url(), Duration.ofMillis(300), Duration.ofMillis(500),
                Duration.ofMillis(200));
        String token = token("grifo-api", llave);
        decoder.decode(token);
        Thread.sleep(300);
        servidor.stop(0);
        assertThat(decoder.decode(token).getClaimAsString("rol")).isEqualTo("DUENO");
    }
}
