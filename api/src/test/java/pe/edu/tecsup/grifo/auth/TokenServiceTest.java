package pe.edu.tecsup.grifo.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import pe.edu.tecsup.grifo.usuario.Rol;
import pe.edu.tecsup.grifo.usuario.Usuario;

/**
 * Pruebas unitarias de GRIFO-22 sobre TokenService: el token lleva quién es el usuario y su rol,
 * vence a las 8 horas y cualquier alteración lo invalida. Usa el mismo codificador y
 * decodificador RS256 que SeguridadConfig, sin levantar Spring.
 */
class TokenServiceTest {

    private static final LlaveDeFirma CLAVE = new LlaveDeFirma("");

    private JwtDecoder decodificador;
    private Usuario operador;

    @BeforeEach
    void preparar() {
        decodificador = decodificadorDe(CLAVE);
        Rol rol = mock(Rol.class);
        when(rol.getCodigo()).thenReturn("OPERADOR");
        // Un usuario ya guardado: tiene id, que viaja en el claim uid.
        operador = mock(Usuario.class);
        when(operador.getId()).thenReturn(15);
        when(operador.getUsername()).thenReturn("juan.isla");
        when(operador.getRol()).thenReturn(rol);
    }

    @Test
    void elTokenIdentificaAlUsuarioYSuRol() {
        Jwt jwt = decodificador.decode(servicio(CLAVE, Duration.ofHours(8)).emitir(operador));

        assertThat(jwt.getClaimAsString("iss")).isEqualTo("grifo-api");
        assertThat(jwt.getSubject()).isEqualTo("juan.isla");
        assertThat(jwt.getClaimAsString("rol")).isEqualTo("OPERADOR");
        assertThat(((Number) jwt.getClaim("uid")).intValue()).isEqualTo(15);
    }

    @Test
    void elTokenVenceALasOchoHoras() {
        Instant antes = Instant.now().minusSeconds(1);

        Jwt jwt = decodificador.decode(servicio(CLAVE, Duration.ofHours(8)).emitir(operador));

        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofHours(8));
        assertThat(jwt.getIssuedAt()).isAfter(antes);
    }

    @Test
    void unTokenAlteradoSeRechaza() {
        String token = servicio(CLAVE, Duration.ofHours(8)).emitir(operador);
        String[] partes = token.split("\\.");
        // Cambiar el rol en la carga útil sin volver a firmar: la firma ya no coincide.
        String cargaFalsa = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                new String(java.util.Base64.getUrlDecoder().decode(partes[1]), StandardCharsets.UTF_8)
                        .replace("OPERADOR", "ADMIN").getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> decodificador.decode(partes[0] + "." + cargaFalsa + "." + partes[2]))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void unTokenFirmadoConOtraClaveSeRechaza() {
        String ajeno = servicio(new LlaveDeFirma(""), Duration.ofHours(8)).emitir(operador);

        assertThatThrownBy(() -> decodificador.decode(ajeno)).isInstanceOf(JwtException.class);
    }

    @Test
    void unTokenVencidoSeRechaza() {
        // El validador tolera 60 s de diferencia de reloj; vencido hace 2 minutos ya no pasa.
        Instant ahora = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("grifo-api").subject("juan.isla").claim("rol", "OPERADOR")
                .issuedAt(ahora.minus(Duration.ofMinutes(10))).expiresAt(ahora.minus(Duration.ofMinutes(2))).build();
        String vencido = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(CLAVE.llave())))
                .encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), claims))
                .getTokenValue();

        assertThatThrownBy(() -> decodificador.decode(vencido)).isInstanceOf(JwtException.class);
    }

    private static TokenService servicio(LlaveDeFirma llave, Duration duracion) {
        return new TokenService(new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(llave.llave()))), duracion, llave);
    }

    private static JwtDecoder decodificadorDe(LlaveDeFirma llave) {
        try {
            return NimbusJwtDecoder.withPublicKey(llave.llave().toRSAPublicKey())
                    .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }
}
