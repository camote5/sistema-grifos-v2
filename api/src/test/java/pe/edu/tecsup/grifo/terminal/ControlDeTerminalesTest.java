package pe.edu.tecsup.grifo.terminal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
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
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.prueba.Acceso;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Control de terminales (V22, docs/v2/backend.md 4.1). Criterios:
 * 1. El administrador desvincula el equipo de una terminal: su credencial deja de servir, se cierran las
 *    sesiones abiertas y la terminal queda sin activar hasta que otro equipo se active.
 * 2. Cada terminal lista los equipos que tuvo: el vinculado, los reemplazados y los desvinculados.
 * 3. El historial de inicios de sesión de una terminal se consulta por rango de fechas (31 días como máximo).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ControlDeTerminalesTest {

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
            usuarios.save(new Usuario("ctl." + rol.toLowerCase(), null, passwordEncoder.encode(CLAVE),
                    roles.findByCodigo(rol).orElseThrow()));
        }
        admin = token(login("ctl.admin", null));
        dueno = token(login("ctl.dueno", null));
        terminal5 = jdbc.queryForObject("SELECT id FROM terminal WHERE estacion_id = ? AND numero = 5", Integer.class,
                Acceso.E01);
    }

    // ---------- 1. desvincular ----------

    @Test
    void desvincularQuitaElPermisoAlEquipoYCierraSuSesion() throws Exception {
        String credencial = activar(terminal5, "PC del instituto");
        login("ctl.operador", credencial).andExpect(status().isOk());
        em.flush();

        desvincular(admin, terminal5).andExpect(status().isOk())
                .andExpect(jsonPath("$.activada").value(false))
                .andExpect(jsonPath("$.activadaEn").doesNotExist())
                .andExpect(jsonPath("$.ocupante").doesNotExist());
        em.flush();
        em.clear();

        login("ctl.operador", credencial).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT motivo_fin FROM sesion_terminal WHERE terminal_id = ?", String.class,
                terminal5)).isEqualTo("CERRADA_ADMIN");
        assertThat(jdbc.queryForObject("SELECT credencial_hash IS NULL FROM terminal WHERE id = ?", Boolean.class,
                terminal5)).isTrue();
    }

    @Test
    void unaTerminalDesvinculadaSeVuelveAActivarConOtroEquipo() throws Exception {
        activar(terminal5, "PC del instituto");
        desvincular(admin, terminal5).andExpect(status().isOk());
        String nueva = activar(terminal5, "Mozilla de la caja");
        em.flush();
        login("ctl.operador", nueva).andExpect(status().isOk());
    }

    @Test
    void sinEquipoVinculadoNoHayQueDesvincular() throws Exception {
        desvincular(admin, terminal5).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La terminal 05 no tiene un equipo vinculado"));
    }

    @Test
    void soloElAdministradorDesvincula() throws Exception {
        activar(terminal5, "PC");
        desvincular(dueno, terminal5).andExpect(status().isForbidden());
    }

    // ---------- 2. equipos ----------

    @Test
    void laTerminalListaLosEquiposQueTuvoDelMasRecienteAlMasAntiguo() throws Exception {
        activar(terminal5, "PC del instituto");
        activar(terminal5, "Mozilla de la caja");
        em.flush();

        equipos(dueno).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].referencia").value("Mozilla de la caja"))
                .andExpect(jsonPath("$[0].estado").value("VINCULADO"))
                .andExpect(jsonPath("$[0].aprobadaPor").value("ctl.admin"))
                .andExpect(jsonPath("$[0].aprobadaEn").exists())
                .andExpect(jsonPath("$[0].activadaEn").exists())
                .andExpect(jsonPath("$[1].referencia").value("PC del instituto"))
                .andExpect(jsonPath("$[1].estado").value("REEMPLAZADO"));

        desvincular(admin, terminal5).andExpect(status().isOk());
        em.flush();
        equipos(admin)
                .andExpect(jsonPath("$[0].estado").value("DESVINCULADO"))
                .andExpect(jsonPath("$[0].desvinculadoPor").value("ctl.admin"))
                .andExpect(jsonPath("$[0].desvinculadoEn").exists())
                .andExpect(jsonPath("$[1].estado").value("REEMPLAZADO"));
    }

    @Test
    void lasSolicitudesSinCanjearNoSonEquipos() throws Exception {
        String solicitud = solicitar("Sin canjear").andReturn().getResponse().getContentAsString();
        aprobar(id(solicitud), terminal5);
        equipos(admin).andExpect(jsonPath("$.length()").value(0));
    }

    // ---------- 3. historial de sesiones ----------

    @Test
    void elHistorialDeLaTerminalTraeSusInicioDeSesionDelRango() throws Exception {
        String credencial = activar(terminal5, "PC");
        login("ctl.operador", credencial).andExpect(status().isOk());
        em.flush();
        LocalDate hoy = LocalDate.now(Fechas.ZONA);

        sesiones(admin, "").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].username").value("ctl.operador"))
                .andExpect(jsonPath("$[0].terminalCodigo").value("05"))
                .andExpect(jsonPath("$[0].vigente").value(true));
        sesiones(dueno, "?desde=" + hoy.minusDays(10) + "&hasta=" + hoy.minusDays(1))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void elRangoDelHistorialSeValida() throws Exception {
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        sesiones(admin, "?desde=" + hoy + "&hasta=" + hoy.minusDays(1))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La fecha inicial va antes de la final"));
        sesiones(admin, "?desde=" + hoy.minusDays(31) + "&hasta=" + hoy)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Consulta hasta 31 días a la vez"));
        mvc.perform(get("/api/v1/terminales/999999/sesiones").header("Authorization", "Bearer " + admin))
                .andExpect(status().isNotFound());
    }

    // ---------- ayudas ----------

    private ResultActions desvincular(String token, int terminal) throws Exception {
        return mvc.perform(post("/api/v1/terminales/" + terminal + "/desvincular")
                .header("Authorization", "Bearer " + token));
    }

    private ResultActions equipos(String token) throws Exception {
        return mvc.perform(get("/api/v1/terminales/" + terminal5 + "/equipos").header("Authorization", "Bearer " + token));
    }

    private ResultActions sesiones(String token, String consulta) throws Exception {
        return mvc.perform(get("/api/v1/terminales/" + terminal5 + "/sesiones" + consulta)
                .header("Authorization", "Bearer " + token));
    }

    private String activar(int terminal, String referencia) throws Exception {
        String solicitud = solicitar(referencia).andReturn().getResponse().getContentAsString();
        String codigo = JsonPath.read(aprobar(id(solicitud), terminal).andReturn().getResponse().getContentAsString(),
                "$.codigo");
        return JsonPath.read(mvc.perform(post("/api/v1/activacion/canje").contentType(MediaType.APPLICATION_JSON)
                .content("{\"solicitudId\":" + id(solicitud) + ",\"secreto\":\"" + JsonPath.read(solicitud, "$.secreto")
                        + "\",\"codigo\":\"" + codigo + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.credencial");
    }

    private ResultActions solicitar(String referencia) throws Exception {
        return mvc.perform(post("/api/v1/activacion/solicitudes").contentType(MediaType.APPLICATION_JSON)
                .content("{\"referencia\":\"" + referencia + "\"}"));
    }

    private ResultActions aprobar(long id, int terminal) throws Exception {
        return mvc.perform(post("/api/v1/terminales/activaciones/" + id + "/aprobar")
                .header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"terminalId\":" + terminal + "}"));
    }

    private ResultActions login(String username, String credencial) throws Exception {
        String terminal = credencial == null ? "" : ",\"terminal\":\"" + credencial + "\"";
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + CLAVE + "\"" + terminal + "}"));
    }

    private static long id(String solicitud) {
        return ((Number) JsonPath.read(solicitud, "$.solicitudId")).longValue();
    }

    private static String token(ResultActions login) throws Exception {
        return JsonPath.read(login.andReturn().getResponse().getContentAsString(), "$.token");
    }
}
