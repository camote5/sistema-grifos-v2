package pe.edu.tecsup.grifo.precios.comun;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.tecsup.grifo.precios.TokensDePrueba;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TokensDePrueba.class)
class SeguridadTest {

    static final String RUTA = "/api/v1/precios/vigentes";
    static final String CLAVE = "clave-de-servicio-de-pruebas";

    @Autowired MockMvc mvc;

    @Test
    void sin_clave_de_servicio_ni_token_es_401() throws Exception {
        mvc.perform(get(RUTA))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(401));
    }

    @Test
    void clave_de_servicio_incorrecta_es_401_aunque_traiga_un_token_valido() throws Exception {
        mvc.perform(get(RUTA).header("X-Grifo-Servicio", "otra-clave"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(get(RUTA).header("X-Grifo-Servicio", "").header("Authorization", TokensDePrueba.dueno()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get(RUTA).header("X-Grifo-Servicio", CLAVE + "x").header("Authorization", TokensDePrueba.dueno()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void la_clave_de_servicio_solo_sirve_para_leer_vigentes() throws Exception {
        mvc.perform(get(RUTA).header("X-Grifo-Servicio", CLAVE)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/parametros").header("X-Grifo-Servicio", CLAVE)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/calculos").header("X-Grifo-Servicio", CLAVE)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/fuentes").header("X-Grifo-Servicio", CLAVE)).andExpect(status().isForbidden());
    }

    @Test
    void un_rol_que_no_es_dueno_ni_admin_es_403() throws Exception {
        mvc.perform(get(RUTA).header("Authorization", "Bearer " + TokensDePrueba.token("OPERADOR", 9)))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }

    @Test
    void un_token_de_otro_emisor_o_vencido_es_401() throws Exception {
        String otroEmisor = TokensDePrueba.token("otro-servicio", "DUENO", 7, Instant.now().plusSeconds(600));
        mvc.perform(get(RUTA).header("Authorization", "Bearer " + otroEmisor)).andExpect(status().isUnauthorized());
        String vencido = TokensDePrueba.token("grifo-api", "DUENO", 7, Instant.now().minusSeconds(120));
        mvc.perform(get(RUTA).header("Authorization", "Bearer " + vencido)).andExpect(status().isUnauthorized());
    }

    @Test
    void un_token_firmado_con_otra_llave_es_401() throws Exception {
        var llaveAjena = new RSAKeyGenerator(2048).keyID("prueba").generate();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer("grifo-api").subject("intruso")
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(600)).claim("rol", "DUENO").build();
        String falso = new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(llaveAjena)))
                .encode(JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).keyId("prueba").build(),
                        claims))
                .getTokenValue();
        mvc.perform(get(RUTA).header("Authorization", "Bearer " + falso)).andExpect(status().isUnauthorized());
    }

    @Test
    void la_salud_es_publica_y_lo_demas_esta_cerrado() throws Exception {
        mvc.perform(get("/actuator/health/readiness")).andExpect(status().isOk());
        mvc.perform(get("/api/v1/inexistente").header("Authorization", TokensDePrueba.dueno()))
                .andExpect(status().isForbidden());
    }

    // m8: una fila por cada endpoint de la emergencia y la intervención (solo DUENO)

    @Test
    void emergencia_liberar_e_intervencion_exigen_token_y_rol_dueno() throws Exception {
        String cuerpo = "{\"sede\":\"E01\",\"producto\":\"GASOHOL_REGULAR\",\"precio\":17.50,"
                + "\"motivo\":\"Petroperú sin lista por el feriado\"}";
        var peticiones = java.util.List.<java.util.function.Supplier<
                org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder>>of(
                () -> org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/precios/emergencia")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo),
                () -> org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .post("/api/v1/precios/emergencia/E01/GASOHOL_REGULAR/liberar"),
                () -> get("/api/v1/intervencion"));
        for (var peticion : peticiones) {
            mvc.perform(peticion.get()).andExpect(status().isUnauthorized());
            mvc.perform(peticion.get().header("X-Grifo-Servicio", CLAVE)).andExpect(status().isForbidden());
            mvc.perform(peticion.get().header("Authorization", TokensDePrueba.admin())).andExpect(status().isForbidden());
            mvc.perform(peticion.get().header("Authorization", "Bearer " + TokensDePrueba.token("OPERADOR", 9)))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void el_panorama_interno_es_de_la_clave_de_servicio_y_el_del_dueno_solo_del_dueno() throws Exception {
        mvc.perform(get("/api/v1/interno/panorama")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/interno/panorama").header("X-Grifo-Servicio", CLAVE)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/interno/panorama").header("Authorization", TokensDePrueba.dueno()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/panorama")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/panorama").header("Authorization", TokensDePrueba.dueno())).andExpect(status().isOk());
        mvc.perform(get("/api/v1/panorama").header("Authorization", TokensDePrueba.admin()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/panorama").header("Authorization", "Bearer " + TokensDePrueba.token("OPERADOR", 9)))
                .andExpect(status().isForbidden());
    }
}
