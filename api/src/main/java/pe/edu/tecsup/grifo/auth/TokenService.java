package pe.edu.tecsup.grifo.auth;

import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import pe.edu.tecsup.grifo.comun.SeguridadConfig;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.usuario.Usuario;

/** Emite los tokens JWT de sesión. */
@Service
public class TokenService {

    static final String EMISOR = "grifo-api";

    private final JwtEncoder encoder;
    private final Duration duracion;
    private final String kid;

    public TokenService(JwtEncoder encoder, @Value("${grifo.jwt.duracion}") Duration duracion, LlaveDeFirma llave) {
        this.encoder = encoder;
        this.duracion = duracion;
        this.kid = llave.llave().getKeyID();
    }

    public String emitir(Usuario usuario) {
        return emitir(usuario, null);
    }

    /** Con sesión de terminal, el token lleva también la terminal, la sesión y la estación (v2). */
    public String emitir(Usuario usuario, SesionTerminal sesion) {
        return emitir(usuario, sesion, duracion);
    }

    /** Con otra duración (docs/v2/backend.md 4.2). */
    public String emitir(Usuario usuario, SesionTerminal sesion, Duration vigencia) {
        return emitir(usuario, sesion, vigencia, false);
    }

    /** navegador marca el token con nav: solo se renueva con la cookie de renovación (V26). */
    public String emitir(Usuario usuario, SesionTerminal sesion, Duration vigencia, boolean navegador) {
        return emitir(usuario, sesion, vigencia, navegador, null);
    }

    /** canal (admin o terminal) marca el token con can si no es null: solo sirve por ese enlace (4.1). */
    public String emitir(Usuario usuario, SesionTerminal sesion, Duration vigencia, boolean navegador,
            String canal) {
        Instant ahora = Instant.now();
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(EMISOR)
                .subject(usuario.getUsername())
                .issuedAt(ahora)
                .expiresAt(ahora.plus(vigencia))
                .claim(Sesion.CLAIM_USUARIO, usuario.getId())
                .claim(SeguridadConfig.CLAIM_ROL, usuario.getRol().getCodigo());
        if (sesion != null) {
            claims.claim(Sesion.CLAIM_TERMINAL, sesion.getTerminal().getId())
                    .claim(Sesion.CLAIM_SESION, sesion.getId())
                    .claim(Sesion.CLAIM_ESTACION, sesion.getTerminal().getEstacion().getId());
            if (sesion.estaPendiente()) {
                claims.claim(Sesion.CLAIM_PENDIENTE, true);
            }
        }
        if (navegador) {
            claims.claim(Sesion.CLAIM_NAVEGADOR, true);
        }
        if (canal != null) {
            claims.claim(Sesion.CLAIM_CANAL, canal);
        }
        JwsHeader cabecera = JwsHeader.with(SignatureAlgorithm.RS256).keyId(kid).build();
        return encoder.encode(JwtEncoderParameters.from(cabecera, claims.build())).getTokenValue();
    }

    public Duration getDuracion() {
        return duracion;
    }
}
