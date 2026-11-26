package pe.edu.tecsup.grifo.central;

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
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** La llave pública del centro: se descarga, se guarda y aguanta que el centro caiga o que lleguen tokens basura. */
class LlavesDelCentroTest {

    private RSAKey llave;
    private HttpServer servidor;
    private final AtomicInteger descargas = new AtomicInteger();
    private volatile boolean caido;

    @BeforeEach
    void servirLaJwks() throws Exception {
        llave = new RSAKeyGenerator(2048).keyID("c1").generate();
        servidor = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        servidor.createContext("/api/v1/auth/jwks", intercambio -> {
            descargas.incrementAndGet();
            byte[] cuerpo = new JWKSet(llave.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
            intercambio.getResponseHeaders().add("Content-Type", "application/json");
            intercambio.sendResponseHeaders(caido ? 503 : 200, caido ? -1 : cuerpo.length);
            if (!caido) {
                intercambio.getResponseBody().write(cuerpo);
            }
            intercambio.close();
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

    private static String token(RSAKey con) {
        Instant ahora = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("grifo-central").subject("ana").issuedAt(ahora)
                .expiresAt(ahora.plusSeconds(600)).claim("rol", "DUENO").build();
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(con))).encode(JwtEncoderParameters.from(
                JwsHeader.with(SignatureAlgorithm.RS256).keyId(con.getKeyID()).build(), claims)).getTokenValue();
    }

    @Test
    void verifica_con_la_llave_del_centro_y_la_descarga_una_sola_vez() {
        JwtDecoder decoder = LlavesDelCentro.decodificador(url());
        assertThat(decoder.decode(token(llave)).getSubject()).isEqualTo("ana");
        decoder.decode(token(llave));
        assertThat(descargas.get()).isEqualTo(1);
    }

    @Test
    void con_el_centro_caido_siguen_valiendo_las_llaves_ya_conocidas_aunque_hayan_caducado() throws Exception {
        JwtDecoder decoder = LlavesDelCentro.decodificador(url(), Duration.ofMillis(50), Duration.ZERO);
        decoder.decode(token(llave));
        caido = true;
        Thread.sleep(120);   // la caché ya caducó: intentará descargar y fallará

        assertThat(decoder.decode(token(llave)).getSubject()).isEqualTo("ana");
    }

    @Test
    void los_tokens_con_una_llave_desconocida_no_hacen_descargar_la_jwks_en_cada_peticion() throws Exception {
        JwtDecoder decoder = LlavesDelCentro.decodificador(url());
        decoder.decode(token(llave));
        RSAKey intruso = new RSAKeyGenerator(2048).keyID("otro").generate();

        for (int i = 0; i < 20; i++) {
            assertThatThrownBy(() -> decoder.decode(token(intruso))).isInstanceOf(BadJwtException.class);
        }
        assertThat(descargas.get()).isLessThanOrEqualTo(2);
    }

    @Test
    void sin_haber_podido_descargar_nunca_la_llave_el_token_se_rechaza_como_no_valido() {
        caido = true;
        JwtDecoder decoder = LlavesDelCentro.decodificador(url());
        // BadJwtException → 401. Cualquier otra JwtException saldría como un 500.
        assertThatThrownBy(() -> decoder.decode(token(llave))).isInstanceOf(BadJwtException.class);
    }

    @Test
    void lo_que_falle_al_verificar_un_token_del_centro_es_un_401_y_no_un_500() {
        TokensDelCentro tokens = new TokensDelCentro(t -> {
            throw new JwtException("la red se cortó");
        });
        assertThatThrownBy(() -> tokens.aceptar(token(llave), null)).isInstanceOf(BadJwtException.class);
    }

    @Test
    void un_token_cifrado_o_ilegible_no_se_toma_por_uno_del_centro() {
        assertThat(TokensDelCentro.diceSerDelCentro("eyJhbGciOiJSU0EtT0FFUCIsImVuYyI6IkEyNTZHQ00ifQ.a.b.c.d")).isFalse();
        assertThat(TokensDelCentro.diceSerDelCentro("esto no es un token")).isFalse();
        assertThat(TokensDelCentro.diceSerDelCentro(token(llave))).isTrue();
    }
}
