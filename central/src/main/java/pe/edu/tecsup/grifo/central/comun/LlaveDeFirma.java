package pe.edu.tecsup.grifo.central.comun;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import java.security.KeyFactory;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * La llave RSA con que ms-central firma los tokens del dueño (RS256). Solo ms-central tiene la
 * parte privada; la pública se publica en la JWKS para que las celdas y ms-precios verifiquen sin poder
 * fabricar tokens. Llega en grifo.central.jwt.clave-privada como PEM PKCS#8 (los saltos de línea pueden venir
 * escritos como \n). Sin llave se genera una al arrancar: los tokens dejan de valer al reiniciar, así
 * que solo sirve en desarrollo y pruebas.
 */
@Component
public class LlaveDeFirma {

    private static final Logger log = LoggerFactory.getLogger(LlaveDeFirma.class);

    private final RSAKey llave;

    public LlaveDeFirma(@Value("${grifo.central.jwt.clave-privada:}") String pem) {
        try {
            RSAPublicKey publica;
            RSAPrivateKey privada;
            if (pem == null || pem.isBlank()) {
                KeyPairGenerator generador = KeyPairGenerator.getInstance("RSA");
                generador.initialize(2048);
                var par = generador.generateKeyPair();
                publica = (RSAPublicKey) par.getPublic();
                privada = (RSAPrivateKey) par.getPrivate();
                log.warn("Sin GRIFO_CENTRAL_JWT_CLAVE_PRIVADA: se generó una llave temporal; los tokens no sobreviven a un "
                        + "reinicio. Configúrala fuera de desarrollo.");
            } else {
                privada = leer(pem);
                if (!(privada instanceof RSAPrivateCrtKey crt)) {
                    throw new IllegalStateException("GRIFO_CENTRAL_JWT_CLAVE_PRIVADA no trae los datos de la llave pública");
                }
                publica = (RSAPublicKey) KeyFactory.getInstance("RSA")
                        .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
            }
            RSAKey sinKid = new RSAKey.Builder(publica).build();
            this.llave = new RSAKey.Builder(publica).privateKey(privada).keyUse(KeyUse.SIGNATURE)
                    .algorithm(JWSAlgorithm.RS256).keyID(sinKid.computeThumbprint().toString()).build();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException | JOSEException e) {
            throw new IllegalStateException("GRIFO_CENTRAL_JWT_CLAVE_PRIVADA no es una llave RSA PKCS#8 válida", e);
        }
    }

    private static RSAPrivateKey leer(String pem) throws NoSuchAlgorithmException, InvalidKeySpecException {
        String base64 = pem.replace("\\n", "\n").replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "").replaceAll("\\s", "");
        try {
            return (RSAPrivateKey) KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(base64)));
        } catch (IllegalArgumentException e) {
            throw new InvalidKeySpecException("PEM mal formado", e);
        }
    }

    /** Con la parte privada: solo para firmar. */
    public RSAKey llave() {
        return llave;
    }

    /** Solo la parte pública, para publicar. */
    public JWKSet publica() {
        return new JWKSet(llave.toPublicJWK());
    }
}
