package pe.edu.tecsup.grifo.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/** Con grifo.jwt.clave-privada en PEM (como llega por variable de entorno) se firma con esa llave. */
class FirmaConLlaveConfiguradaTest extends FirmaBaseDePrueba {

    static final KeyPair PAR = par();

    @DynamicPropertySource
    static void llave(DynamicPropertyRegistry registro) {
        // Como llega por una variable de entorno: los saltos de línea escritos como \n.
        String pem = ("-----BEGIN PRIVATE KEY-----\n"
                + Base64.getMimeEncoder(64, "\n".getBytes()).encodeToString(PAR.getPrivate().getEncoded())
                + "\n-----END PRIVATE KEY-----").replace("\n", "\\n");
        registro.add("grifo.jwt.clave-privada", () -> pem);
    }

    @Test
    void seFirmaConLaLlaveConfigurada() throws Exception {
        String n = JsonPath.read(jwks(), "$.keys[0].n");
        String esperado = Base64.getUrlEncoder().withoutPadding().encodeToString(
                sinCeroInicial(((RSAPublicKey) PAR.getPublic()).getModulus().toByteArray()));
        assertThat(n).isEqualTo(esperado);
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + token()))
                .andExpect(status().isOk());
    }

    private static byte[] sinCeroInicial(byte[] bytes) {
        return bytes[0] == 0 ? java.util.Arrays.copyOfRange(bytes, 1, bytes.length) : bytes;
    }

    private static KeyPair par() {
        try {
            KeyPairGenerator generador = KeyPairGenerator.getInstance("RSA");
            generador.initialize(2048);
            return generador.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
