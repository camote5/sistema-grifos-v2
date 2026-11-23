package pe.edu.tecsup.grifo.comun;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * El documento OpenAPI (/v3/api-docs) alimenta los tipos del front: solo el administrador lo lee, salvo que
 * {@code grifo.openapi.publico=true}. No se expone ninguna interfaz extra (sin Swagger UI).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class OpenApiTest {

    private static final String CLAVE = "clave-segura-123";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private UsuarioRepository usuarios;
    @Autowired
    private RolRepository roles;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private String admin;
    private String operador;

    @BeforeEach
    void preparar() throws Exception {
        usuarios.save(new Usuario("prueba.oa.admin", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("ADMIN").orElseThrow()));
        usuarios.save(new Usuario("prueba.oa.operador", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("OPERADOR").orElseThrow()));
        admin = Acceso.token(mvc, jdbc, "prueba.oa.admin", CLAVE);
        operador = Acceso.token(mvc, jdbc, "prueba.oa.operador", CLAVE);
    }

    @Test
    void sinTokenNoSeLee() throws Exception {
        mvc.perform(get("/v3/api-docs")).andExpect(status().isUnauthorized());
    }

    @Test
    void elOperadorNoLoLee() throws Exception {
        mvc.perform(get("/v3/api-docs").header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }

    @Test
    void elAdminLeeElDocumentoConLasRutasDeLaApi() throws Exception {
        mvc.perform(get("/v3/api-docs").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.openapi").exists())
                .andExpect(jsonPath("$.paths['/api/v1/ventas']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/auth/login']").exists());
    }

    @Test
    void losEsquemasConNombreAmbiguoTienenNombreUnico() throws Exception {
        mvc.perform(get("/v3/api-docs").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.components.schemas.CierreDeCajaRequest").exists())
                .andExpect(jsonPath("$.components.schemas.CombustibleDelReporte").exists())
                .andExpect(jsonPath("$.components.schemas.OperadorDelReporte").exists())
                .andExpect(jsonPath("$.components.schemas.ClienteDelComprobanteRequest").exists())
                .andExpect(jsonPath("$.components.schemas.PagoDeCreditoRequest").exists())
                .andExpect(jsonPath("$.components.schemas.PagoDeVentaRequest").exists())
                .andExpect(jsonPath("$.paths['/api/v1/cajas/{id}/cierre'].post.requestBody.content['application/json'].schema['$ref']")
                        .value("#/components/schemas/CierreDeCajaRequest"));
    }

    @Test
    void laVersionYamlTieneLasMismasReglas() throws Exception {
        mvc.perform(get("/v3/api-docs.yaml")).andExpect(status().isUnauthorized());
        mvc.perform(get("/v3/api-docs.yaml").header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
        mvc.perform(get("/v3/api-docs.yaml").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk());
    }

    @Test
    void noSeSirveSwaggerUi() throws Exception {
        // Una ruta desconocida da 401 sin token y 404 con él: Swagger UI se comporta igual.
        mvc.perform(get("/swagger-ui.html")).andExpect(status().isUnauthorized());
        mvc.perform(get("/swagger-ui.html").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
        mvc.perform(get("/swagger-ui/index.html").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
    }

    /** Con {@code grifo.openapi.publico=true} el documento se lee sin token. */
    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @TestPropertySource(properties = "grifo.openapi.publico=true")
    class Publico {

        @Autowired
        private MockMvc mvcPublico;

        @Test
        void sinTokenSeLee() throws Exception {
            mvcPublico.perform(get("/v3/api-docs"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.paths['/api/v1/ventas']").exists());
        }

        @Test
        void laVersionYamlTambienSeLeeSinToken() throws Exception {
            mvcPublico.perform(get("/v3/api-docs.yaml")).andExpect(status().isOk());
        }
    }
}
