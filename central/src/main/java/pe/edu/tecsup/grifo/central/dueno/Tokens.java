package pe.edu.tecsup.grifo.central.dueno;

import java.time.Duration;
import java.time.Instant;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import pe.edu.tecsup.grifo.central.comun.LlaveDeFirma;
import pe.edu.tecsup.grifo.central.comun.SeguridadConfig;

/** Emite los tokens del dueño: RS256, emisor grifo-central, rol DUENO. Las celdas y ms-precios los verifican con la JWKS. */
@Service
public class Tokens {

    private final JwtEncoder codificador;
    private final Duration duracion;
    private final String kid;

    public Tokens(JwtEncoder codificador, @Value("${grifo.central.jwt.duracion:8h}") Duration duracion, LlaveDeFirma llave) {
        this.codificador = codificador;
        this.duracion = duracion;
        this.kid = llave.llave().getKeyID();
    }

    public String emitir(Dueno dueno) {
        Instant ahora = Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(SeguridadConfig.EMISOR).subject(dueno.getUsername())
                .issuedAt(ahora).expiresAt(ahora.plus(duracion))
                .claim(SeguridadConfig.CLAIM_DUENO, dueno.getId())
                .claim(SeguridadConfig.CLAIM_ROL, SeguridadConfig.DUENO)
                .claim("nom", dueno.getNombre()).build();
        JwsHeader cabecera = JwsHeader.with(SignatureAlgorithm.RS256).keyId(kid).build();
        return codificador.encode(JwtEncoderParameters.from(cabecera, claims)).getTokenValue();
    }

    public long segundos() {
        return duracion.toSeconds();
    }
}
