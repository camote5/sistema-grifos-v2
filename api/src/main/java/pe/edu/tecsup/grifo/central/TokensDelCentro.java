package pe.edu.tecsup.grifo.central;

import com.nimbusds.jwt.JWTParser;
import com.nimbusds.jwt.SignedJWT;
import java.text.ParseException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Component;
import pe.edu.tecsup.grifo.comun.SeguridadConfig;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.usuario.Usuario;

/**
 * Los tokens del dueño que firma ms-central (emisor grifo-central, rol DUENO). La celda los verifica con la llave
 * pública del centro (su JWKS: {@link LlavesDelCentro}) y los convierte en una sesión local del
 * dueño: solo consulta y bloquea, como cualquier DUENO. Sin GRIFO_CENTRAL_URL no se acepta ninguno.
 */
@Component
public class TokensDelCentro {

    public static final String EMISOR = "grifo-central";
    /** Marca los tokens que vinieron del centro. */
    public static final String CLAIM_CENTRO = "cen";

    private final JwtDecoder decodificador;

    @Autowired
    public TokensDelCentro(ClienteCentral cliente) {
        this(cliente.url().isEmpty() ? null : LlavesDelCentro.decodificador(cliente.url() + "/api/v1/auth/jwks"));
    }

    /** Para pruebas, con la llave del centro ya en mano. */
    public TokensDelCentro(JwtDecoder decodificador) {
        this.decodificador = decodificador;
    }

    public boolean activo() {
        return decodificador != null;
    }

    /** true si el token dice venir del centro. Solo mira el emisor, sin verificar nada: eso lo hace {@link #aceptar}. */
    public static boolean diceSerDelCentro(String token) {
        try {
            // solo los firmados: de uno cifrado (JWE) no se pueden leer los claims
            return JWTParser.parse(token) instanceof SignedJWT firmado && firmado.getJWTClaimsSet() != null
                    && EMISOR.equals(firmado.getJWTClaimsSet().getIssuer());
        } catch (ParseException | RuntimeException e) {
            return false;
        }
    }

    /**
     * Verifica la firma y el vencimiento con la llave del centro, exige el rol DUENO y devuelve el token con los
     * claims de una sesión local del dueño: nada de lo que traiga sobre terminales o canales se conserva.
     */
    public Jwt aceptar(String token, DuenoDelCentro duenos) {
        if (decodificador == null) {
            throw new BadJwtException("Esta sede no tiene un centro configurado");
        }
        Jwt verificado;
        try {
            verificado = decodificador.decode(token);
        } catch (BadJwtException e) {
            throw e;
        } catch (JwtException e) {
            // cualquier otra falla (p. ej. de red) saldría como un 500: para quien llama, el token no pudo verificarse
            throw new BadJwtException("No se pudo verificar el token del centro", e);
        }
        if (!EMISOR.equals(verificado.getClaimAsString("iss"))
                || !"DUENO".equals(verificado.getClaimAsString(SeguridadConfig.CLAIM_ROL))
                || verificado.getSubject() == null || verificado.getSubject().isBlank()) {
            throw new BadJwtException("El token del centro no es de un dueño");
        }
        Usuario local = duenos.usuarioDe(verificado.getSubject());
        return Jwt.withTokenValue(token).headers(h -> h.putAll(verificado.getHeaders()))
                .issuer(EMISOR).subject(local.getUsername())
                .issuedAt(verificado.getIssuedAt()).expiresAt(verificado.getExpiresAt())
                .claim(Sesion.CLAIM_USUARIO, local.getId())
                .claim(SeguridadConfig.CLAIM_ROL, "DUENO")
                .claim(CLAIM_CENTRO, true).build();
    }
}
