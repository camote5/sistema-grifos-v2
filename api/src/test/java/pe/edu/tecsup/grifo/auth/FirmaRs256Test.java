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

/**
 * Tokens firmados con RS256 (docs/v2/backend.md 4.16). Criterios:
 * 1. El token lleva alg RS256 y un kid que está en la JWKS pública, que no trae la parte privada.
 * 2. Un token HS256 (el esquema anterior) o firmado con otra llave RSA no entra.
 */
class FirmaRs256Test extends FirmaBaseDePrueba {

    @Test
    void elTokenVaFirmadoConRs256YSuKidEstaEnLaJwks() throws Exception {
        String token = token();
        assertThat(cabecera(token).get("alg")).isEqualTo("RS256");
        String jwks = jwks();
        List<String> kids = JsonPath.read(jwks, "$.keys[*].kid");
        assertThat(kids).containsExactly((String) cabecera(token).get("kid"));
        assertThat((List<?>) JsonPath.read(jwks, "$.keys[?(@.d || @.p || @.q)]")).isEmpty();
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("rs.dueno"));
    }

    @Test
    void unTokenHs256NoEntra() throws Exception {
        SignedJWT viejo = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), reclamos());
        viejo.sign(new MACSigner("secreto-solo-para-desarrollo-local-cambiar-en-despliegue"));
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + viejo.serialize()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unTokenFirmadoConOtraLlaveRsaNoEntra() throws Exception {
        KeyPairGenerator generador = KeyPairGenerator.getInstance("RSA");
        generador.initialize(2048);
        SignedJWT ajeno = new SignedJWT(new JWSHeader(JWSAlgorithm.RS256), reclamos());
        ajeno.sign(new RSASSASigner(generador.generateKeyPair().getPrivate()));
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + ajeno.serialize()))
                .andExpect(status().isUnauthorized());
    }

    private JWTClaimsSet reclamos() {
        Usuario u = usuarios.findByUsername("rs.dueno").orElseThrow();
        return new JWTClaimsSet.Builder().issuer("grifo-api").subject("rs.dueno")
                .issueTime(new Date()).expirationTime(new Date(System.currentTimeMillis() + 60_000))
                .claim("uid", u.getId()).claim("rol", "DUENO").build();
    }
}
