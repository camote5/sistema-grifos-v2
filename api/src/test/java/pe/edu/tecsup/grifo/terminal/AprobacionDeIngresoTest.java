package pe.edu.tecsup.grifo.terminal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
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
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Aprobación de cada ingreso a terminal (v2, docs/v2/backend.md 4.2). Criterios:
 * 1. El ingreso de un operador queda PENDIENTE y su token solo sirve para esperar (/auth/**).
 * 2. El administrador ve las solicitudes y las aprueba o rechaza; nadie más las resuelve.
 * 3. Aprobado, la terminal renueva el token sin volver a escribir el PIN y ya puede trabajar.
 * 4. Rechazado, la sesión se cierra y la renovación responde con el motivo.
 * 5. Los avisos en vivo se abren con un ticket de un solo uso.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "grifo.terminales.aprobar-ingresos=true")
class AprobacionDeIngresoTest {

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
    @Autowired
    private JwtDecoder decodificador;
    @PersistenceContext
    private EntityManager em;

    private String admin;
    private String dueno;

    @BeforeEach
    void preparar() throws Exception {
        Acceso.terminal(jdbc);
        for (String rol : new String[] {"ADMIN", "OPERADOR", "DUENO"}) {
            usuarios.save(new Usuario("apr." + rol.toLowerCase(), null, passwordEncoder.encode(CLAVE),
                    roles.findByCodigo(rol).orElseThrow()));
        }
        admin = token(login("apr.admin", null));
        dueno = token(login("apr.dueno", null));
    }

    // ---------- 1. ingreso pendiente ----------

    @Test
    void elIngresoDelOperadorQuedaPendienteYSuTokenSoloSirveParaEsperar() throws Exception {
        String respuesta = login("apr.operador", Acceso.CREDENCIAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.terminal.estado").value("PENDIENTE"))
                .andReturn().getResponse().getContentAsString();
        String pendiente = JsonPath.read(respuesta, "$.token");
        assertThat(decodificador.decode(pendiente).getClaimAsBoolean("pen")).isTrue();

        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + pendiente)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/productos").header("Authorization", "Bearer " + pendiente))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/terminales/actual").header("Authorization", "Bearer " + pendiente))
                .andExpect(status().isForbidden());
        renovar(pendiente).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Tu ingreso aún espera la aprobación del administrador"));
    }

    @Test
    void elAdministradorQueEntraAUnaTerminalNoEspera() throws Exception {
        login("apr.admin", Acceso.CREDENCIAL).andExpect(jsonPath("$.terminal.estado").value("APROBADA"));
    }

    // ---------- 2 y 3. aprobar ----------

    @Test
    void alAprobarLaTerminalRenuevaElTokenYYaPuedeTrabajar() throws Exception {
        String pendiente = token(login("apr.operador", Acceso.CREDENCIAL));
        long sesion = sesionDe(pendiente);

        mvc.perform(get("/api/v1/terminales/solicitudes").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.sesionId == " + sesion + ")].nombre").value("apr.operador"))
                .andExpect(jsonPath("$[?(@.sesionId == " + sesion + ")].terminalCodigo").value("T-PRUEBA"));
        resolver(admin, sesion, "aprobar", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("APROBADA"));
        em.flush();
        em.clear();

        String trabajo = JsonPath.read(renovar(pendiente).andExpect(status().isOk())
                .andExpect(jsonPath("$.terminal.estado").value("APROBADA"))
                .andReturn().getResponse().getContentAsString(), "$.token");
        assertThat(decodificador.decode(trabajo).getClaims()).doesNotContainKey("pen");
        assertThat(sesionDe(trabajo)).isEqualTo(sesion);
        mvc.perform(get("/api/v1/productos").header("Authorization", "Bearer " + trabajo)).andExpect(status().isOk());
        // El token pendiente sigue sin servir para trabajar.
        mvc.perform(get("/api/v1/productos").header("Authorization", "Bearer " + pendiente))
                .andExpect(status().isForbidden());
        resolver(admin, sesion, "aprobar", null).andExpect(status().isUnprocessableContent());
    }

    @Test
    void soloElAdministradorResuelveLasSolicitudes() throws Exception {
        long sesion = sesionDe(token(login("apr.operador", Acceso.CREDENCIAL)));
        mvc.perform(get("/api/v1/terminales/solicitudes").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk());
        resolver(dueno, sesion, "aprobar", null).andExpect(status().isForbidden());
        resolver(dueno, sesion, "rechazar", "no").andExpect(status().isForbidden());
    }

    // ---------- 4. rechazar ----------

    @Test
    void alRechazarSeCierraLaSesionYLaTerminalRecibeElMotivo() throws Exception {
        String pendiente = token(login("apr.operador", Acceso.CREDENCIAL));
        long sesion = sesionDe(pendiente);
        resolver(admin, sesion, "rechazar", "No te toca turno hoy").andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("RECHAZADA"))
                .andExpect(jsonPath("$.motivoFin").value("RECHAZADA"))
                .andExpect(jsonPath("$.fin").isNotEmpty());
        em.flush();
        em.clear();

        renovar(pendiente).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("El administrador rechazó tu ingreso: No te toca turno hoy"));
        mvc.perform(get("/api/v1/terminales/solicitudes").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[?(@.sesionId == " + sesion + ")]").isEmpty());
    }

    // ---------- 5. avisos en vivo ----------

    @Test
    void losAvisosSeAbrenConUnTicketDeUnSoloUso() throws Exception {
        String pendiente = token(login("apr.operador", Acceso.CREDENCIAL));
        String ticket = JsonPath.read(mvc.perform(post("/api/v1/auth/eventos/ticket")
                        .header("Authorization", "Bearer " + pendiente))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.ticket");

        mvc.perform(get("/api/v1/eventos").param("ticket", ticket)).andExpect(request().asyncStarted());
        mvc.perform(get("/api/v1/eventos").param("ticket", ticket)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/eventos").param("ticket", "inventado")).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/eventos")).andExpect(status().isForbidden());
    }

    @Test
    void siYaFueAprobadoElAvisoLlegaApenasSeConecta() throws Exception {
        String pendiente = token(login("apr.operador", Acceso.CREDENCIAL));
        resolver(admin, sesionDe(pendiente), "aprobar", null);
        em.flush();
        em.clear();
        String ticket = JsonPath.read(mvc.perform(post("/api/v1/auth/eventos/ticket")
                .header("Authorization", "Bearer " + pendiente)).andReturn().getResponse().getContentAsString(), "$.ticket");
        String eventos = mvc.perform(get("/api/v1/eventos").param("ticket", ticket))
                .andExpect(request().asyncStarted()).andReturn().getResponse().getContentAsString();
        assertThat(eventos).contains("event:aprobada");
    }

    // ---------- 6. monitoreo ----------

    @Test
    void elMonitoreoIndicaSiElIngresoDeLaTerminalEstaPorAprobar() throws Exception {
        String pendiente = token(login("apr.operador", Acceso.CREDENCIAL));
        String terminal = "$.terminales[?(@.codigo == 'T-PRUEBA')]";
        mvc.perform(get("/api/v1/monitoreo/estaciones/" + Acceso.E01).header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath(terminal + ".ocupante").value("apr.operador"))
                .andExpect(jsonPath(terminal + ".ocupantePendiente").value(true));

        resolver(admin, sesionDe(pendiente), "aprobar", null).andExpect(status().isOk());
        em.flush();
        em.clear();
        mvc.perform(get("/api/v1/monitoreo/estaciones/" + Acceso.E01).header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath(terminal + ".ocupantePendiente").value(false));
    }

    // ---------- ayudas ----------

    private ResultActions login(String username, String credencial) throws Exception {
        String terminal = credencial == null ? "" : ",\"terminal\":\"" + credencial + "\"";
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + CLAVE + "\"" + terminal + "}"));
    }

    private ResultActions renovar(String token) throws Exception {
        return mvc.perform(post("/api/v1/auth/renovar").header("Authorization", "Bearer " + token));
    }

    private ResultActions resolver(String token, long sesion, String accion, String motivo) throws Exception {
        var peticion = post("/api/v1/terminales/sesiones/" + sesion + "/" + accion).header("Authorization",
                "Bearer " + token);
        if ("rechazar".equals(accion)) {
            peticion.contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"" + motivo + "\"}");
        }
        return mvc.perform(peticion);
    }

    private long sesionDe(String token) {
        return ((Number) decodificador.decode(token).getClaims().get("sid")).longValue();
    }

    private static String token(ResultActions login) throws Exception {
        return JsonPath.read(login.andReturn().getResponse().getContentAsString(), "$.token");
    }
}
