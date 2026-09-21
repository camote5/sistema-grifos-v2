package pe.edu.tecsup.grifo.auth;

import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import pe.edu.tecsup.grifo.comun.SeguridadConfig;
import pe.edu.tecsup.grifo.usuario.Usuario;

/** Emite los tokens JWT de sesión. */
@Service
public class TokenService {

    static final String EMISOR = "grifo-api";

    private final JwtEncoder encoder;
    private final Duration duracion;

    public TokenService(JwtEncoder encoder, @Value("${grifo.jwt.duracion}") Duration duracion) {
        this.encoder = encoder;
        this.duracion = duracion;
    }

    public String emitir(Usuario usuario) {
        Instant ahora = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(EMISOR)
                .subject(usuario.getUsername())
                .issuedAt(ahora)
                .expiresAt(ahora.plus(duracion))
                .claim("uid", usuario.getId())
                .claim(SeguridadConfig.CLAIM_ROL, usuario.getRol().getCodigo())
                .build();
        JwsHeader cabecera = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(cabecera, claims)).getTokenValue();
    }

    public Duration getDuracion() {
        return duracion;
    }
}
