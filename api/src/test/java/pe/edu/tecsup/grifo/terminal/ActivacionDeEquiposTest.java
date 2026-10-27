package pe.edu.tecsup.grifo.terminal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Activación de equipos sin la cuenta del administrador (V14, docs/v2/backend.md 4.1). Criterios:
 * 1. El equipo pide activarse con una referencia; el administrador aprueba asignándole una terminal
 *    y recibe el código, que solo sirve en el navegador que lo pidió (su secreto), una vez.
 * 2. Rechazar, vencer, anular por intentos o aprobar otra para la misma terminal la deja sin efecto.
 * 3. Activar de nuevo una terminal deja sin efecto al equipo anterior; el historial sigue en ella.
 * 4. La activación antigua (el administrador en el equipo) ya no existe.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ActivacionDeEquiposTest {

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
    @PersistenceContext
    private EntityManager em;

    private String admin;
    private String dueno;
    private int terminal5;

    @BeforeEach
    void preparar() throws Exception {
        for (String rol : new String[] {"ADMIN", "OPERADOR", "DUENO"}) {
            usuarios.save(new Usuario("act." + rol.toLowerCase(), null, passwordEncoder.encode(CLAVE),
                    roles.findByCodigo(rol).orElseThrow()));
        }
        admin = token(login("act.admin", null));
        dueno = token(login("act.dueno", null));
        terminal5 = terminal(5);
    }

    // ---------- 1. activar ----------

    @Test
    void elEquipoSeActivaComoLaTerminalQueAsignaElAdministrador() throws Exception {
        String solicitud = solicitar("PC caja isla 3").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long id = id(solicitud);
        String secreto = JsonPath.read(solicitud, "$.secreto");

        mvc.perform(get("/api/v1/terminales/activaciones").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.id == " + id + ")].referencia").value("PC caja isla 3"));
        canjear(id, secreto, "AAAA-BBBB").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El administrador aún no aprueba este equipo"));

        String codigo = JsonPath.read(aprobar(admin, id, terminal5).andExpect(status().isOk())
                .andExpect(jsonPath("$.terminalCodigo").value("05"))
                .andExpect(jsonPath("$.islaCodigo").value("I-03"))
                .andExpect(jsonPath("$.reemplaza").value(false))
                .andReturn().getResponse().getContentAsString(), "$.codigo");
        assertThat(codigo).matches("[A-Z2-9]{4}-[A-Z2-9]{4}");
        canjear(id, "otro-navegador", codigo).andExpect(status().isForbidden());
        String credencial = JsonPath.read(canjear(id, secreto, codigo.toLowerCase())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.terminal.codigo").value("05"))
                .andReturn().getResponse().getContentAsString(), "$.credencial");
        em.flush();

        login("act.operador", credencial).andExpect(status().isOk())
                .andExpect(jsonPath("$.terminal.codigo").value("05"));
        canjear(id, secreto, codigo).andExpect(status().isUnprocessableContent());
        assertThat(jdbc.queryForObject("SELECT secreto_hash <> ? AND codigo_hash <> ? FROM solicitud_activacion "
                + "WHERE id = ?", Boolean.class, secreto, codigo, id)).isTrue();
    }

    @Test
    void soloElAdministradorApruebaYRechaza() throws Exception {
        long id = id(solicitar("PC").andReturn().getResponse().getContentAsString());
        mvc.perform(get("/api/v1/terminales/activaciones").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk());
        aprobar(dueno, id, terminal5).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/terminales/activaciones")).andExpect(status().isUnauthorized());
    }

    @Test
    void noSeAsignaUnaTerminalInactivaNiSinNumero() throws Exception {
        long id = id(solicitar("PC").andReturn().getResponse().getContentAsString());
        jdbc.update("UPDATE terminal SET activo = false WHERE id = ?", terminal(6));
        em.clear();
        aprobar(admin, id, terminal(6)).andExpect(status().isUnprocessableContent());
        aprobar(admin, id, Acceso.terminal(jdbc)).andExpect(status().isUnprocessableContent());
        aprobar(admin, id, terminal(7)).andExpect(status().isOk());
    }

    // ---------- 2. sin efecto ----------

    @Test
    void cincoCodigosIncorrectosAnulanLaSolicitud() throws Exception {
        String solicitud = solicitar("PC").andReturn().getResponse().getContentAsString();
        long id = id(solicitud);
        String secreto = JsonPath.read(solicitud, "$.secreto");
        String codigo = codigoDe(aprobar(admin, id, terminal5));
        for (int quedan = 4; quedan >= 1; quedan--) {
            canjear(id, secreto, "ZZZZ-ZZZZ").andExpect(jsonPath("$.detail").value("Código incorrecto. Te quedan "
                    + quedan + (quedan == 1 ? " intento" : " intentos")));
        }
        canjear(id, secreto, "ZZZZ-ZZZZ")
                .andExpect(jsonPath("$.detail").value("Código incorrecto. La solicitud se anuló; envía una nueva"));
        canjear(id, secreto, codigo).andExpect(status().isUnprocessableContent());
    }

    @Test
    void unRechazoLlegaConSuMotivo() throws Exception {
        String solicitud = solicitar("PC desconocida").andReturn().getResponse().getContentAsString();
        long id = id(solicitud);
        mvc.perform(post("/api/v1/terminales/activaciones/" + id + "/rechazar").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"No reconozco este equipo\"}"))
                .andExpect(status().isNoContent());
        canjear(id, JsonPath.read(solicitud, "$.secreto"), "AAAA-BBBB").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("El administrador rechazó la activación: No reconozco este equipo"));
    }

    @Test
    void alAprobarOtraSolicitudParaLaMismaTerminalLaAnteriorDejaDeServir() throws Exception {
        String primera = solicitar("PC 1").andReturn().getResponse().getContentAsString();
        String segunda = solicitar("PC 2").andReturn().getResponse().getContentAsString();
        String codigoPrimera = codigoDe(aprobar(admin, id(primera), terminal5));
        String codigoSegunda = codigoDe(aprobar(admin, id(segunda), terminal5));

        canjear(id(primera), JsonPath.read(primera, "$.secreto"), codigoPrimera)
                .andExpect(status().isUnprocessableContent());
        canjear(id(segunda), JsonPath.read(segunda, "$.secreto"), codigoSegunda).andExpect(status().isOk());
    }

    @Test
    void unaSolicitudVencidaNoSeMuestraYSuCanjeDiceQueVencio() throws Exception {
        String solicitud = solicitar("PC").andReturn().getResponse().getContentAsString();
        long id = id(solicitud);
        String codigo = codigoDe(aprobar(admin, id, terminal5));
        long otra = id(solicitar("PC otra").andReturn().getResponse().getContentAsString());
        em.flush();
        jdbc.update("UPDATE solicitud_activacion SET vence_en = now() - interval '1 minute' WHERE id IN (?, ?)", id,
                otra);
        em.clear();

        mvc.perform(get("/api/v1/terminales/activaciones").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.id == " + otra + ")]").isEmpty());
        canjear(id, JsonPath.read(solicitud, "$.secreto"), codigo).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La solicitud venció o ya se usó; envía una nueva"));
    }

    @Test
    void hayUnTopeDeSolicitudesPendientes() throws Exception {
        long abiertas = jdbc.queryForObject("SELECT count(*) FROM solicitud_activacion WHERE estado = 'PENDIENTE' "
                + "AND vence_en > now()", Long.class);
        for (long i = abiertas; i < 20; i++) {
            solicitar("PC " + i).andExpect(status().isCreated());
        }
        solicitar("Una más").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Hay demasiadas solicitudes pendientes; pide al administrador que las revise"));
    }

    // ---------- 3. activar de nuevo ----------

    @Test
    void reactivarLaTerminalDejaSinEfectoAlEquipoAnteriorYConservaElHistorial() throws Exception {
        String primera = activar(terminal5);
        login("act.operador", primera).andExpect(status().isOk());
        em.flush();
        String segunda = activar(terminal5);
        em.flush();
        em.clear();

        login("act.operador", primera).andExpect(status().isForbidden());
        login("act.operador", segunda).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_terminal WHERE terminal_id = ?", Integer.class,
                terminal5)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT motivo_fin FROM sesion_terminal WHERE terminal_id = ? ORDER BY id LIMIT 1",
                String.class, terminal5)).isEqualTo("CERRADA_ADMIN");
    }

    // ---------- 4. activación antigua ----------

    @Test
    void laActivacionAntiguaYaNoExiste() throws Exception {
        mvc.perform(post("/api/v1/terminales/" + terminal5 + "/activacion").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/terminales/activar").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"codigo\":\"AAAA-BBBB\"}"))
                .andExpect(status().is4xxClientError());  // 405: la ruta coincide con GET /terminales/{id}
    }

    // ---------- ayudas ----------

    private String activar(int terminal) throws Exception {
        String solicitud = solicitar("PC").andReturn().getResponse().getContentAsString();
        String codigo = codigoDe(aprobar(admin, id(solicitud), terminal));
        return JsonPath.read(canjear(id(solicitud), JsonPath.read(solicitud, "$.secreto"), codigo)
                .andReturn().getResponse().getContentAsString(), "$.credencial");
    }

    private ResultActions solicitar(String referencia) throws Exception {
        return mvc.perform(post("/api/v1/activacion/solicitudes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"referencia\":\"" + referencia + "\"}"));
    }

    private ResultActions aprobar(String token, long id, int terminal) throws Exception {
        return mvc.perform(post("/api/v1/terminales/activaciones/" + id + "/aprobar")
                .header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content("{\"terminalId\":" + terminal + "}"));
    }

    private ResultActions canjear(long id, String secreto, String codigo) throws Exception {
        return mvc.perform(post("/api/v1/activacion/canje").contentType(MediaType.APPLICATION_JSON)
                .content("{\"solicitudId\":" + id + ",\"secreto\":\"" + secreto + "\",\"codigo\":\"" + codigo + "\"}"));
    }

    private ResultActions login(String username, String credencial) throws Exception {
        String terminal = credencial == null ? "" : ",\"terminal\":\"" + credencial + "\"";
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + CLAVE + "\"" + terminal + "}"));
    }

    private int terminal(int numero) {
        return jdbc.queryForObject("SELECT id FROM terminal WHERE estacion_id = ? AND numero = ?", Integer.class,
                Acceso.E01, numero);
    }

    private static long id(String solicitud) {
        return ((Number) JsonPath.read(solicitud, "$.solicitudId")).longValue();
    }

    private static String codigoDe(ResultActions aprobacion) throws Exception {
        return JsonPath.read(aprobacion.andReturn().getResponse().getContentAsString(), "$.codigo");
    }

    private static String token(ResultActions login) throws Exception {
        return JsonPath.read(login.andReturn().getResponse().getContentAsString(), "$.token");
    }
}
