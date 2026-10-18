package pe.edu.tecsup.grifo.comun;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas de GRIFO-19: qué rol puede usar cada grupo de rutas.
 *
 * La matriz es una tabla de decisión: método × ruta × rol → PERMITIDO o DENEGADO. Se prueba
 * solo el permiso, no el endpoint: varias rutas todavía no existen y se construyen en
 * historias posteriores, pero ya quedan protegidas.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class PermisosPorRolTest {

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
    void crearUnUsuarioPorRol() {
        for (String rol : new String[] {"ADMIN", "CAJERO", "PLAYERO"}) {
            usuarios.save(new Usuario("prueba." + rol.toLowerCase(), null, passwordEncoder.encode(CLAVE),
                    roles.findByCodigo(rol).orElseThrow()));
        }
    }

    // ---------- matriz de permisos ----------

    @ParameterizedTest(name = "{2} {0} {1} → {3}")
    @CsvSource({
            // Configuración del grifo: todos consultan, solo el administrador modifica.
            "GET,    /api/v1/productos,   PLAYERO, PERMITIDO",
            "GET,    /api/v1/islas,       CAJERO,  PERMITIDO",
            "POST,   /api/v1/productos,   ADMIN,   PERMITIDO",
            "POST,   /api/v1/productos,   CAJERO,  DENEGADO",
            "PUT,    /api/v1/productos/1/precio, CAJERO, DENEGADO",
            "PUT,    /api/v1/tanques/1,   PLAYERO, DENEGADO",
            "DELETE, /api/v1/islas/1,     CAJERO,  DENEGADO",
            // Inventario: todos consultan, solo el administrador registra recepciones y mediciones.
            "GET,    /api/v1/recepciones, PLAYERO, PERMITIDO",
            "POST,   /api/v1/recepciones, ADMIN,   PERMITIDO",
            "POST,   /api/v1/recepciones, CAJERO,  DENEGADO",
            "POST,   /api/v1/recepciones, PLAYERO, DENEGADO",
            "GET,    /api/v1/mediciones,  CAJERO,  PERMITIDO",
            "POST,   /api/v1/mediciones,  PLAYERO, DENEGADO",
            "GET,    /api/v1/tanques/1/merma, PLAYERO, PERMITIDO",
            // Operación en la isla: registra el playero, el cajero solo consulta.
            "POST,   /api/v1/lecturas,    PLAYERO, PERMITIDO",
            "POST,   /api/v1/despachos,   PLAYERO, PERMITIDO",
            "POST,   /api/v1/despachos,   CAJERO,  DENEGADO",
            "GET,    /api/v1/despachos,   CAJERO,  PERMITIDO",
            // Caja: el cajero y el administrador, nunca el playero.
            "POST,   /api/v1/ventas,      CAJERO,  PERMITIDO",
            "POST,   /api/v1/ventas,      PLAYERO, DENEGADO",
            "GET,    /api/v1/turnos-caja, PLAYERO, DENEGADO",
            // Clientes: el cajero consulta, el administrador gestiona.
            "GET,    /api/v1/clientes,    CAJERO,  PERMITIDO",
            "GET,    /api/v1/clientes,    PLAYERO, DENEGADO",
            "POST,   /api/v1/clientes,    CAJERO,  DENEGADO",
            "POST,   /api/v1/clientes,    ADMIN,   PERMITIDO",
            // Reportes y usuarios: solo el administrador.
            "GET,    /api/v1/reportes,    ADMIN,   PERMITIDO",
            "GET,    /api/v1/reportes,    CAJERO,  DENEGADO",
            "GET,    /api/v1/usuarios,    PLAYERO, DENEGADO",
    })
    void cadaRolSoloAccedeASusRutas(String metodo, String ruta, String rol, String esperado) throws Exception {
        int estado = mvc.perform(request(HttpMethod.valueOf(metodo), ruta)
                        .header("Authorization", "Bearer " + tokenDe(rol))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andReturn().getResponse().getStatus();

        // DENEGADO = 403. PERMITIDO = la seguridad dejó pasar la petición: puede responder 200,
        // 400 (datos inválidos) o 404 (el endpoint aún no existe), pero nunca 401 ni 403.
        if (esperado.equals("DENEGADO")) {
            assertThat(estado).isEqualTo(403);
        } else {
            assertThat(estado).isNotIn(401, 403);
        }
    }

    @Test
    void sinTokenNingunaRutaDeNegocioEsAccesible() throws Exception {
        mvc.perform(get("/api/v1/productos")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/despachos")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/reportes")).andExpect(status().isUnauthorized());
    }

    @Test
    void lasRutasPublicasNoPidenToken() throws Exception {
        mvc.perform(get("/api/salud")).andExpect(status().isOk());
    }

    // ---------- formato de los errores (RFC 9457) ----------

    @Test
    void elError401TieneFormatoProblemDetails() throws Exception {
        mvc.perform(get("/api/v1/productos"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("No autenticado"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.instance").value("/api/v1/productos"));
    }

    @Test
    void unTokenAlteradoTambienDevuelveProblemDetails() throws Exception {
        String token = tokenDe("CAJERO");
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + token + "x"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("No autenticado"));
    }

    @Test
    void elError403TieneFormatoProblemDetails() throws Exception {
        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + tokenDe("PLAYERO")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Acceso denegado"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Tu rol no tiene permiso para esta operación"));
    }

    // ---------- utilidades ----------

    private String tokenDe(String rol) throws Exception {
        String cuerpo = "{\"username\":\"prueba." + rol.toLowerCase() + "\",\"password\":\"" + CLAVE + "\"}";
        String respuesta = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(respuesta, "$.token");
    }
}
