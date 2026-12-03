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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas de GRIFO-19: qué rol puede usar cada grupo de rutas, con los roles de la v2
 * (docs/v2/backend.md, sección 5).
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
    @Autowired
    private JdbcTemplate jdbc;

    @BeforeEach
    void crearUnUsuarioPorRol() {
        for (String rol : new String[] {"ADMIN", "OPERADOR", "DUENO", "REPORTES"}) {
            usuarios.save(new Usuario("prueba." + rol.toLowerCase(), null, passwordEncoder.encode(CLAVE),
                    roles.findByCodigo(rol).orElseThrow()));
        }
    }

    // ---------- matriz de permisos ----------

    @ParameterizedTest(name = "{2} {0} {1} → {3}")
    @CsvSource({
            // Configuración: las personas consultan, solo el administrador modifica.
            "GET,    /api/v1/productos,   OPERADOR, PERMITIDO",
            "GET,    /api/v1/islas,       DUENO,    PERMITIDO",
            "GET,    /api/v1/estaciones,  OPERADOR, PERMITIDO",
            "GET,    /api/v1/empresa,     DUENO,    PERMITIDO",
            "POST,   /api/v1/productos,   ADMIN,    PERMITIDO",
            "POST,   /api/v1/productos,   OPERADOR, DENEGADO",
            "GET,    /api/v1/productos/1/precios-por-estacion, ADMIN,    PERMITIDO",
            "GET,    /api/v1/productos/1/precios-por-estacion, DUENO,    PERMITIDO",
            "GET,    /api/v1/productos/1/precios-por-estacion, OPERADOR, DENEGADO",
            "GET,    /api/v1/productos/1/precios-por-estacion, REPORTES, DENEGADO",
            "PUT,    /api/v1/productos/1/precio, DUENO, PERMITIDO",
            "PUT,    /api/v1/productos/1/precio, ADMIN, DENEGADO",
            "PUT,    /api/v1/productos/1/precio, OPERADOR, DENEGADO",
            "POST,   /api/v1/estaciones/1/bloqueo, DUENO, PERMITIDO",
            "POST,   /api/v1/estaciones/1/bloqueo, ADMIN, DENEGADO",
            "POST,   /api/v1/estaciones/1/bloqueo, OPERADOR, DENEGADO",
            "GET,    /api/v1/terminales/actual, DUENO, DENEGADO",
            "POST,   /api/v1/cajas/actual/entrega, OPERADOR, PERMITIDO",
            "POST,   /api/v1/cajas/actual/entrega, DUENO, DENEGADO",
            "PUT,    /api/v1/tanques/1,   OPERADOR, DENEGADO",
            "DELETE, /api/v1/islas/1,     DUENO,    DENEGADO",
            "POST,   /api/v1/estaciones,  DUENO,    DENEGADO",
            "PUT,    /api/v1/empresa,     OPERADOR, DENEGADO",
            "PUT,    /api/v1/empresa,     ADMIN,    PERMITIDO",
            // Inventario: las personas consultan, solo el administrador registra.
            "GET,    /api/v1/recepciones, OPERADOR, PERMITIDO",
            "POST,   /api/v1/recepciones, ADMIN,    PERMITIDO",
            "POST,   /api/v1/recepciones, OPERADOR, DENEGADO",
            "POST,   /api/v1/recepciones, DUENO,    DENEGADO",
            "GET,    /api/v1/mediciones,  DUENO,    PERMITIDO",
            "POST,   /api/v1/mediciones,  OPERADOR, DENEGADO",
            "GET,    /api/v1/tanques/1/merma, OPERADOR, PERMITIDO",
            // Playa: el operador registra lecturas y vende; el dueño solo consulta.
            "POST,   /api/v1/lecturas,    OPERADOR, PERMITIDO",
            "POST,   /api/v1/lecturas,    DUENO,    DENEGADO",
            "GET,    /api/v1/despachos,   DUENO,    PERMITIDO",
            "POST,   /api/v1/ventas,      OPERADOR, PERMITIDO",
            "POST,   /api/v1/ventas,      DUENO,    DENEGADO",
            "POST,   /api/v1/ventas/cotizacion, OPERADOR, PERMITIDO",
            "POST,   /api/v1/ventas/cotizacion, ADMIN,    PERMITIDO",
            "POST,   /api/v1/ventas/cotizacion, DUENO,    DENEGADO",
            "POST,   /api/v1/cajas,       OPERADOR, PERMITIDO",
            "GET,    /api/v1/cajas,       DUENO,    PERMITIDO",
            "POST,   /api/v1/cajas/1/cierre, OPERADOR, DENEGADO",
            "POST,   /api/v1/cajas/1/cierre, ADMIN,    PERMITIDO",
            "GET,    /api/v1/comprobantes, OPERADOR, PERMITIDO",
            "POST,   /api/v1/comprobantes/1/nota-credito, OPERADOR, DENEGADO",
            // Envíos a SUNAT y descargas del XML y del CDR: el administrador y el dueño.
            "GET,    /api/v1/comprobantes/envios, OPERADOR, DENEGADO",
            "GET,    /api/v1/comprobantes/envios, DUENO,    PERMITIDO",
            "GET,    /api/v1/comprobantes/1/xml,  OPERADOR, DENEGADO",
            "GET,    /api/v1/comprobantes/1/cdr,  OPERADOR, DENEGADO",
            // Clientes: el operador consulta, el administrador gestiona.
            "GET,    /api/v1/clientes,    OPERADOR, PERMITIDO",
            // Líneas de crédito: el padrón de unidades lo gestiona el administrador; el dueño consulta.
            "GET,    /api/v1/clientes/1/unidades, OPERADOR, DENEGADO",
            "GET,    /api/v1/clientes/1/unidades, DUENO,    PERMITIDO",
            "POST,   /api/v1/clientes/1/unidades, DUENO,    DENEGADO",
            "GET,    /api/v1/clientes/1/linea, OPERADOR, DENEGADO",
            "GET,    /api/v1/clientes/1/linea, DUENO,    PERMITIDO",
            "POST,   /api/v1/clientes/1/linea, DUENO,    DENEGADO",
            "GET,    /api/v1/clientes/1/periodos, DUENO, PERMITIDO",
            "POST,   /api/v1/clientes/1/pagos, DUENO,    DENEGADO",
            "POST,   /api/v1/clientes/1/pagos, OPERADOR, DENEGADO",
            "GET,    /api/v1/clientes/1/documentos/1, OPERADOR, DENEGADO",
            "GET,    /api/v1/clientes/1/cuenta, OPERADOR, DENEGADO",
            "GET,    /api/v1/clientes/1/comprobantes/descarga, OPERADOR, DENEGADO",
            "POST,   /api/v1/clientes,    OPERADOR, DENEGADO",
            "POST,   /api/v1/clientes,    ADMIN,    PERMITIDO",
            // Terminales: el dueño consulta, el administrador gestiona.
            "GET,    /api/v1/terminales,  DUENO,    PERMITIDO",
            "GET,    /api/v1/terminales,  OPERADOR, DENEGADO",
            "POST,   /api/v1/terminales,  DUENO,    DENEGADO",
            // Reportes, monitoreo e IA.
            "GET,    /api/v1/reportes/diario, ADMIN,    PERMITIDO",
            "GET,    /api/v1/reportes/diario, DUENO,    PERMITIDO",
            "GET,    /api/v1/reportes/diario, REPORTES, PERMITIDO",
            "GET,    /api/v1/reportes/diario, OPERADOR, DENEGADO",
            "GET,    /api/v1/monitoreo/estaciones, DUENO,    PERMITIDO",
            "GET,    /api/v1/monitoreo/estaciones, OPERADOR, DENEGADO",
            "GET,    /api/v1/novedades,   ADMIN,    PERMITIDO",
            "GET,    /api/v1/novedades,   DUENO,    PERMITIDO",
            "GET,    /api/v1/novedades,   OPERADOR, DENEGADO",
            "GET,    /api/v1/novedades,   REPORTES, DENEGADO",
            "POST,   /api/v1/analisis-ia, REPORTES, PERMITIDO",
            "POST,   /api/v1/analisis-ia, ADMIN,    DENEGADO",
            "GET,    /api/v1/analisis-ia, DUENO,    PERMITIDO",
            // La cuenta de servicio solo lee reportes: nada más del sistema.
            "GET,    /api/v1/productos,   REPORTES, DENEGADO",
            "GET,    /api/v1/ventas,      REPORTES, DENEGADO",
            // Trabajadores: el dueño consulta, el administrador gestiona.
            "GET,    /api/v1/trabajadores, DUENO,   PERMITIDO",
            "GET,    /api/v1/trabajadores, OPERADOR, DENEGADO",
            "POST,   /api/v1/trabajadores, DUENO,   DENEGADO",
            "POST,   /api/v1/trabajadores, ADMIN,   PERMITIDO",
            // Usuarios: solo el administrador.
            "GET,    /api/v1/usuarios,    OPERADOR, DENEGADO",
            "POST,   /api/v1/auth/registro, DUENO,  DENEGADO",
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
        // Los datos del equipo se piden antes de ingresar: con credencial inválida 403 (no 401), sin ella 400.
        mvc.perform(post("/api/v1/auth/terminal/equipo").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/auth/terminal/equipo").contentType(MediaType.APPLICATION_JSON)
                .content("{\"terminal\":\"inventada\"}")).andExpect(status().isForbidden());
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
        String token = tokenDe("DUENO");
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + token + "x"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("No autenticado"));
    }

    @Test
    void elError403TieneFormatoProblemDetails() throws Exception {
        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + tokenDe("DUENO")))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.title").value("Acceso denegado"))
                .andExpect(jsonPath("$.status").value(403))
                .andExpect(jsonPath("$.detail").value("Tu rol no tiene permiso para esta operación"));
    }

    // ---------- utilidades ----------

    /** El operador entra desde la terminal de prueba; los demás roles, sin terminal. */
    private String tokenDe(String rol) throws Exception {
        if (rol.equals("OPERADOR")) {
            return Acceso.token(mvc, jdbc, "prueba.operador", CLAVE);
        }
        String cuerpo = "{\"username\":\"prueba." + rol.toLowerCase() + "\",\"password\":\"" + CLAVE + "\"}";
        String respuesta = mvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON).content(cuerpo))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(respuesta, "$.token");
    }
}
