package pe.edu.tecsup.grifo.central;

import com.nimbusds.jwt.JWTParser;
import java.text.ParseException;
import java.time.Duration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;
import pe.edu.tecsup.grifo.comun.SeguridadConfig;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.usuario.Usuario;

/**
 * Los tokens del dueño que firma ms-central (emisor grifo-central, rol DUENO). La celda los verifica con la llave
 * pública del centro (su JWKS, descargada con tiempos cortos y guardada) y los convierte en una sesión local del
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
        this(cliente.url().isEmpty() ? null : conJwks(cliente.url() + "/api/v1/auth/jwks"));
    }

    /** Para pruebas, con la llave del centro ya en mano. */
    public TokensDelCentro(JwtDecoder decodificador) {
        this.decodificador = decodificador;
    }

    private static JwtDecoder conJwks(String url) {
        SimpleClientHttpRequestFactory fabrica = new SimpleClientHttpRequestFactory();
        fabrica.setConnectTimeout(Duration.ofSeconds(2));
        fabrica.setReadTimeout(Duration.ofSeconds(5));
        return NimbusJwtDecoder.withJwkSetUri(url).jwsAlgorithm(SignatureAlgorithm.RS256)
                .restOperations(new RestTemplate(fabrica)).build();
    }

    public boolean activo() {
        return decodificador != null;
    }

    /** true si el token dice venir del centro. Solo mira el emisor, sin verificar nada: eso lo hace {@link #aceptar}. */
    public static boolean diceSerDelCentro(String token) {
        try {
            return EMISOR.equals(JWTParser.parse(token).getJWTClaimsSet().getIssuer());
        } catch (ParseException e) {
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
        Jwt verificado = decodificador.decode(token);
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
