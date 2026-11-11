package pe.edu.tecsup.grifo.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas de GRIFO-18. Cada prueba crea sus propios usuarios y, al ser @Transactional,
 * todo se deshace al terminar: la base compartida queda como estaba.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AuthControllerTest {

    private static final String CLAVE = "clave-segura-123";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UsuarioRepository usuarios;
    @Autowired
    private RolRepository roles;
    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void crearUsuariosDePrueba() {
        crearUsuario("prueba.admin", "ADMIN");
        crearUsuario("prueba.dueno", "DUENO");
    }

    // ---------- inicio de sesión ----------

    @Test
    void loginCorrectoDevuelveTokenYDatosDelUsuario() throws Exception {
        mvc.perform(login("prueba.dueno", CLAVE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tipo").value("Bearer"))
                .andExpect(jsonPath("$.expiraEnSegundos").value(8 * 3600))
                .andExpect(jsonPath("$.usuario.username").value("prueba.dueno"))
                .andExpect(jsonPath("$.usuario.rol").value("DUENO"))
                .andExpect(jsonPath("$.token").isNotEmpty());
    }

    @Test
    void loginIgnoraMayusculasYEspaciosEnElUsuario() throws Exception {
        mvc.perform(login("  Prueba.Dueno ", CLAVE)).andExpect(status().isOk());
    }

    @Test
    void contrasenaIncorrectaDevuelve401() throws Exception {
        mvc.perform(login("prueba.dueno", "otra-clave"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("Credenciales inválidas"));
    }

    @Test
    void usuarioInexistenteDaElMismoMensajeQueContrasenaIncorrecta() throws Exception {
        String mensaje = "Usuario o contraseña incorrectos. Te quedan 4 intentos";
        mvc.perform(login("no.existe", CLAVE))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(mensaje));
        mvc.perform(login("prueba.dueno", "otra-clave"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(mensaje));
    }

    @Test
    void usuarioInactivoNoPuedeIniciarSesion() throws Exception {
        Usuario inactivo = crearUsuario("prueba.inactivo", "OPERADOR");
        inactivo.desactivar();
        mvc.perform(login("prueba.inactivo", CLAVE)).andExpect(status().isUnauthorized());
    }

    @Test
    void loginSinDatosDevuelve400ConLosCamposQueFaltan() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.username").exists())
                .andExpect(jsonPath("$.errores.password").exists());
    }

    // ---------- uso del token ----------

    @Test
    void sinTokenUnEndpointProtegidoDevuelve401() throws Exception {
        mvc.perform(get("/api/v1/auth/yo")).andExpect(status().isUnauthorized());
    }

    @Test
    void conTokenValidoSeIdentificaAlUsuario() throws Exception {
        String token = tokenDe("prueba.dueno");
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("prueba.dueno"))
                .andExpect(jsonPath("$.rol").value("DUENO"));
    }

    @Test
    void unTokenAlteradoSeRechaza() throws Exception {
        String token = tokenDe("prueba.dueno");
        String alterado = token.substring(0, token.length() - 4) + "abcd";
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + alterado))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void elEndpointDeSaludSigueSiendoPublico() throws Exception {
        mvc.perform(get("/api/salud")).andExpect(status().isOk());
    }

    // ---------- registro ----------

    @Test
    void unAdminPuedeRegistrarUsuariosYLaContrasenaSeGuardaCifrada() throws Exception {
        mvc.perform(registro(tokenDe("prueba.admin"), "nuevo.dueno", "DUENO"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("nuevo.dueno"))
                .andExpect(jsonPath("$.rol").value("DUENO"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());

        Usuario guardado = usuarios.findByUsername("nuevo.dueno").orElseThrow();
        assertThat(guardado.getPasswordHash()).startsWith("$2").isNotEqualTo(CLAVE);
    }

    @Test
    void unDuenoNoPuedeRegistrarUsuarios() throws Exception {
        mvc.perform(registro(tokenDe("prueba.dueno"), "intento", "ADMIN"))
                .andExpect(status().isForbidden());
    }

    @Test
    void sinTokenNoSePuedeRegistrar() throws Exception {
        mvc.perform(post("/api/v1/auth/registro").contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpoRegistro("intento", "ADMIN")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registrarUnUsuarioExistenteDevuelve409() throws Exception {
        mvc.perform(registro(tokenDe("prueba.admin"), "prueba.dueno", "DUENO"))
                .andExpect(status().isConflict());
    }

    @Test
    void registrarConRolInexistenteDevuelve400() throws Exception {
        mvc.perform(registro(tokenDe("prueba.admin"), "otro", "GERENTE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errores.rol").exists());
    }

    // ---------- utilidades ----------

    private Usuario crearUsuario(String username, String rol) {
        return usuarios.save(new Usuario(username, null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo(rol).orElseThrow()));
    }

    private static org.springframework.test.web.servlet.RequestBuilder login(String username, String password) {
        return post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}");
    }

    private String tokenDe(String username) throws Exception {
        String respuesta = mvc.perform(login(username, CLAVE)).andReturn().getResponse().getContentAsString();
        return JsonPath.read(respuesta, "$.token");
    }

    private static org.springframework.test.web.servlet.RequestBuilder registro(String token, String username, String rol) {
        return post("/api/v1/auth/registro").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(cuerpoRegistro(username, rol));
    }

    private static String cuerpoRegistro(String username, String rol) {
        return "{\"username\":\"" + username + "\",\"password\":\"" + CLAVE + "\",\"rol\":\"" + rol + "\"}";
    }
}
