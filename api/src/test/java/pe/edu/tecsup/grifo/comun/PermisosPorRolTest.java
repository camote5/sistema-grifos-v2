package pe.edu.tecsup.grifo.comun;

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
 * La matriz es una tabla de decisión: método × ruta × rol → resultado. Un 403 significa que la
 * seguridad bloqueó la petición. Un 404 significa que la seguridad la dejó pasar y el endpoint
 * todavía no existe (se construye en historias posteriores): lo que se prueba aquí es el permiso.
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
            "GET,    /api/v1/productos, PLAYERO, 404",
            "GET,    /api/v1/islas,     CAJERO,  404",
            "POST,   /api/v1/productos, ADMIN,   404",
            "POST,   /api/v1/productos, CAJERO,  403",
            "PUT,    /api/v1/tanques/1, PLAYERO, 403",
            "DELETE, /api/v1/islas/1,   CAJERO,  403",
            // Operación en la isla: registra el playero, el cajero solo consulta.
            "POST,   /api/v1/lecturas,  PLAYERO, 404",
            "POST,   /api/v1/despachos, PLAYERO, 404",
            "POST,   /api/v1/despachos, CAJERO,  403",
            "GET,    /api/v1/despachos, CAJERO,  404",
            // Caja: el cajero y el administrador, nunca el playero.
            "POST,   /api/v1/ventas,      CAJERO,  404",
            "POST,   /api/v1/ventas,      PLAYERO, 403",
            "GET,    /api/v1/turnos-caja, PLAYERO, 403",
            // Clientes: el cajero consulta, el administrador gestiona.
            "GET,    /api/v1/clientes,  CAJERO,  404",
            "GET,    /api/v1/clientes,  PLAYERO, 403",
            "POST,   /api/v1/clientes,  CAJERO,  403",
            "POST,   /api/v1/clientes,  ADMIN,   404",
            // Reportes y usuarios: solo el administrador.
            "GET,    /api/v1/reportes,  ADMIN,   404",
            "GET,    /api/v1/reportes,  CAJERO,  403",
            "GET,    /api/v1/usuarios,  PLAYERO, 403",
    })
    void cadaRolSoloAccedeASusRutas(String metodo, String ruta, String rol, int esperado) throws Exception {
        mvc.perform(request(HttpMethod.valueOf(metodo), ruta)
                        .header("Authorization", "Bearer " + tokenDe(rol))
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().is(esperado));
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
