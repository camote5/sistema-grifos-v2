package pe.edu.tecsup.grifo.terminal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas de terminales y sesiones (v2, docs/v2/backend.md 4.1 y 4.2). Criterios:
 * 1. Las terminales son las numeradas de cada isla (V14): nacen sin activar y no cambian de estación.
 * 2. El equipo se activa con un código de un solo uso que vence; recibe una credencial.
 * 3. Un operador solo inicia sesión desde una terminal activa; el token lleva la terminal.
 * 4. Un usuario tiene una sola sesión abierta: entrar en otra terminal cierra la anterior.
 * 5. El historial muestra en qué terminal trabajó cada operador y cuándo salió.
 * 6. Desactivar la terminal o generar un código nuevo deja sin efecto la credencial anterior.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TerminalControllerTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String BASE = "/api/v1/terminales";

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
    @Autowired
    private JwtDecoder decodificador;
    @PersistenceContext
    private EntityManager em;

    private String admin;
    private String dueno;
    private int isla;

    @BeforeEach
    void preparar() throws Exception {
        for (String rol : new String[] {"ADMIN", "OPERADOR", "DUENO"}) {
            usuarios.save(new Usuario("prueba." + rol.toLowerCase(), null, passwordEncoder.encode(CLAVE),
                    roles.findByCodigo(rol).orElseThrow()));
        }
        admin = loginSinTerminal("prueba.admin");
        dueno = loginSinTerminal("prueba.dueno");
        isla = jdbc.queryForObject("SELECT id FROM isla WHERE estacion_id = ? AND numero = 1", Integer.class,
                Acceso.E01);
    }

    // ---------- 1. registro ----------

    @Test
    void lasTerminalesNumeradasNacenSinActivar() throws Exception {
        mvc.perform(get(BASE + "/" + terminal(3)).header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value("03"))
                .andExpect(jsonPath("$.numero").value(3))
                .andExpect(jsonPath("$.islaCodigo").value("I-02"))
                .andExpect(jsonPath("$.estacionCodigo").value("E01"))
                .andExpect(jsonPath("$.activada").value(false))
                .andExpect(jsonPath("$.ocupante").isEmpty());
    }

    @Test
    void laIslaDebeSerDeLaMismaEstacion() throws Exception {
        short e02 = jdbc.queryForObject("INSERT INTO estacion (codigo, nombre, direccion, codigo_sunat) "
                + "VALUES ('T-E02', 'Otra', 'Av. 2', '0009') RETURNING id", Short.class);
        jdbc.queryForList("SELECT asegurar_islas(?::smallint, 1::smallint)", e02);
        Short islaDeOtra = jdbc.queryForObject("SELECT id FROM isla WHERE estacion_id = ?", Short.class, e02);
        mvc.perform(put(BASE + "/" + terminal(1)).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"X\",\"islaId\":" + islaDeOtra + ",\"activo\":true}"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void elDuenoConsultaPeroNoRegistraTerminales() throws Exception {
        mvc.perform(get(BASE).header("Authorization", "Bearer " + dueno)).andExpect(status().isOk());
        mvc.perform(post(BASE).header("Authorization", "Bearer " + dueno).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"estacionId\":1,\"codigo\":\"T-X\",\"nombre\":\"X\"}"))
                .andExpect(status().isForbidden());
    }

    // ---------- 2. activación ----------

    @Test
    void elCodigoDeActivacionEntregaLaCredencialUnaSolaVez() throws Exception {
        int id = terminal(1);
        String codigo = generarCodigo(id);
        assertThat(codigo).matches("[A-Z2-9]{4}-[A-Z2-9]{4}");

        activar(codigo.toLowerCase())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.terminal.activada").value(true))
                .andExpect(jsonPath("$.credencial").isNotEmpty());
        activar(codigo).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El código de activación no es válido"));
    }

    @Test
    void unCodigoVencidoNoActiva() throws Exception {
        int id = terminal(1);
        String codigo = generarCodigo(id);
        em.flush();
        jdbc.update("UPDATE terminal SET activacion_vence = now() - interval '1 minute' WHERE id = ?", id);
        em.clear();
        activar(codigo).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El código de activación venció; genera uno nuevo"));
    }

    @Test
    void laBaseSoloGuardaHashesDeLaCredencialYDelCodigo() throws Exception {
        int id = terminal(1);
        String codigo = generarCodigo(id);
        em.flush();
        assertThat(jdbc.queryForObject("SELECT activacion_hash FROM terminal WHERE id = ?", String.class, id))
                .hasSize(64).doesNotContain(codigo);
        String credencial = credencialDe(activar(codigo));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT credencial_hash FROM terminal WHERE id = ?", String.class, id))
                .hasSize(64).isNotEqualTo(credencial);
    }

    // ---------- 3. inicio de sesión del operador ----------

    @Test
    void elOperadorSinTerminalNoEntra() throws Exception {
        mvc.perform(login("prueba.operador", null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Los operadores inician sesión desde una terminal registrada"));
        mvc.perform(login("prueba.operador", "credencial-inventada"))
                .andExpect(status().isForbidden());
    }

    @Test
    void elOperadorEntraDesdeLaTerminalYElTokenLaLleva() throws Exception {
        int id = terminal(1);
        String credencial = credencialDe(activar(generarCodigo(id)));

        String respuesta = mvc.perform(login("prueba.operador", credencial))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.terminal.codigo").value("01"))
                .andExpect(jsonPath("$.terminal.islaCodigo").value("I-01"))
                .andExpect(jsonPath("$.terminal.estacionCodigo").value("E01"))
                .andReturn().getResponse().getContentAsString();

        Map<String, Object> claims = decodificador.decode(JsonPath.read(respuesta, "$.token")).getClaims();
        assertThat(((Number) claims.get("tid")).intValue()).isEqualTo(id);
        assertThat(((Number) claims.get("est")).intValue()).isEqualTo(Acceso.E01);
        assertThat(((Number) claims.get("sid")).longValue())
                .isEqualTo(((Number) JsonPath.read(respuesta, "$.terminal.sesionId")).longValue());

        mvc.perform(get(BASE + "/" + id).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.ocupante.username").value("prueba.operador"));
    }

    // ---------- 4 y 5. una sesión a la vez e historial ----------

    @Test
    void entrarEnOtraTerminalCierraLaAnteriorYQuedaElHistorial() throws Exception {
        String credencial1 = credencialDe(activar(generarCodigo(terminal(1))));
        String credencial2 = credencialDe(activar(generarCodigo(terminal(2))));
        String token1 = tokenDe(mvc.perform(login("prueba.operador", credencial1)));
        String token2 = tokenDe(mvc.perform(login("prueba.operador", credencial2)));

        mvc.perform(get(BASE + "/sesiones").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.terminalCodigo == '02')].vigente").value(true))
                .andExpect(jsonPath("$[?(@.terminalCodigo == '01')].motivoFin").value("REEMPLAZADA"));

        mvc.perform(post("/api/v1/auth/salir").header("Authorization", "Bearer " + token2))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/auth/salir").header("Authorization", "Bearer " + token1))
                .andExpect(status().isNoContent());
        mvc.perform(get(BASE + "/sesiones").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.terminalCodigo == '02')].motivoFin").value("SALIDA"))
                .andExpect(jsonPath("$[?(@.terminalCodigo == '01')].motivoFin").value("REEMPLAZADA"));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_terminal s JOIN usuario u ON u.id = s.usuario_id "
                + "WHERE u.username = 'prueba.operador' AND s.fin IS NULL", Integer.class)).isZero();
    }

    @Test
    void elAdministradorPuedeCerrarLaSesionDeUnOperador() throws Exception {
        String credencial = credencialDe(activar(generarCodigo(terminal(1))));
        String respuesta = mvc.perform(login("prueba.operador", credencial)).andReturn().getResponse()
                .getContentAsString();
        long sesion = ((Number) JsonPath.read(respuesta, "$.terminal.sesionId")).longValue();

        mvc.perform(post(BASE + "/sesiones/" + sesion + "/cerrar").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.motivoFin").value("CERRADA_ADMIN"))
                .andExpect(jsonPath("$.vigente").value(false));
    }

    // ---------- 6. revocar la credencial ----------

    @Test
    void desactivarLaTerminalCierraSusSesionesYRechazaSuCredencial() throws Exception {
        int id = terminal(1);
        String credencial = credencialDe(activar(generarCodigo(id)));
        mvc.perform(login("prueba.operador", credencial)).andExpect(status().isOk());

        mvc.perform(put(BASE + "/" + id).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombre\":\"Fuera de servicio\",\"islaId\":" + isla + ",\"activo\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ocupante").isEmpty());
        mvc.perform(login("prueba.operador", credencial)).andExpect(status().isForbidden());
    }

    @Test
    void unCodigoNuevoInvalidaLaCredencialDelEquipoAnterior() throws Exception {
        int id = terminal(1);
        String anterior = credencialDe(activar(generarCodigo(id)));
        String nueva = credencialDe(activar(generarCodigo(id)));

        mvc.perform(login("prueba.operador", anterior)).andExpect(status().isForbidden());
        mvc.perform(login("prueba.operador", nueva)).andExpect(status().isOk());
    }

    // ---------- utilidades ----------

    /** Id de la terminal numerada de la estación principal (V14). */
    private int terminal(int numero) {
        return jdbc.queryForObject("SELECT id FROM terminal WHERE estacion_id = ? AND numero = ?", Integer.class,
                Acceso.E01, numero);
    }

    private String generarCodigo(int terminalId) throws Exception {
        String respuesta = mvc.perform(post(BASE + "/" + terminalId + "/activacion")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(respuesta, "$.codigo");
    }

    private ResultActions activar(String codigo) throws Exception {
        return mvc.perform(post(BASE + "/activar").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"" + codigo + "\"}"));
    }

    private static String credencialDe(ResultActions activacion) throws Exception {
        return JsonPath.read(activacion.andReturn().getResponse().getContentAsString(), "$.credencial");
    }

    private org.springframework.test.web.servlet.RequestBuilder login(String username, String credencial) {
        return post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + CLAVE + "\""
                        + (credencial != null ? ",\"terminal\":\"" + credencial + "\"" : "") + "}");
    }

    private String loginSinTerminal(String username) throws Exception {
        return tokenDe(mvc.perform(login(username, null)));
    }

    private static String tokenDe(ResultActions login) throws Exception {
        return JsonPath.read(login.andReturn().getResponse().getContentAsString(), "$.token");
    }
}
