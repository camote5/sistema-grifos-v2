package pe.edu.tecsup.grifo.auth;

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
 * Ingreso del operador con PIN en una terminal activada (v2, docs/v2/backend.md 4.2). Criterios:
 * 1. El administrador asigna el PIN (4 a 6 dígitos, no obvio) solo a operadores; se guarda su hash.
 * 2. La terminal lista los operadores activos con PIN; sin credencial válida no lista a nadie.
 * 3. Con el PIN correcto se abre la sesión de terminal, igual que con la contraseña.
 * 4. Cinco intentos fallidos seguidos bloquean el PIN 15 minutos; la contraseña sigue sirviendo.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class IngresoConPinTest {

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
    private int operador;

    @BeforeEach
    void preparar() throws Exception {
        Acceso.terminal(jdbc);
        usuarios.save(new Usuario("pin.admin", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("ADMIN").orElseThrow()));
        operador = usuarios.save(new Usuario("pin.operador", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("OPERADOR").orElseThrow())).getId();
        admin = JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"pin.admin\",\"password\":\"" + CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString(), "$.token");
    }

    // ---------- 1. asignar el PIN ----------

    @Test
    void elAdministradorAsignaElPinYSoloSeGuardaSuHash() throws Exception {
        asignarPin(operador, "2580").andExpect(status().isNoContent());
        em.flush();
        String hash = jdbc.queryForObject("SELECT pin_hash FROM usuario WHERE id = ?", String.class, operador);
        assertThat(hash).isNotEqualTo("2580").startsWith("$2");
        mvc.perform(get("/api/v1/usuarios/" + operador).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.tienePin").value(true));
    }

    @Test
    void unPinObvioOMalFormadoSeRechaza() throws Exception {
        for (String obvio : new String[] {"1111", "1234", "654321"}) {
            asignarPin(operador, obvio).andExpect(status().isUnprocessableContent());
        }
        asignarPin(operador, "12a4").andExpect(status().isBadRequest());
        asignarPin(operador, "123").andExpect(status().isBadRequest());
    }

    @Test
    void soloLosOperadoresTienenPin() throws Exception {
        int dueno = usuarios.save(new Usuario("pin.dueno", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("DUENO").orElseThrow())).getId();
        asignarPin(dueno, "2580").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Solo los operadores entran con PIN"));
    }

    // ---------- 2. lista de la terminal ----------

    @Test
    void laTerminalListaSoloOperadoresActivosConPin() throws Exception {
        asignarPin(operador, "2580");
        usuarios.save(new Usuario("pin.sinpin", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("OPERADOR").orElseThrow()));

        operadores(Acceso.CREDENCIAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.usuarioId == " + operador + ")].nombre").value("pin.operador"))
                .andExpect(jsonPath("$[?(@.nombre == 'pin.sinpin')]").isEmpty());
    }

    @Test
    void sinUnaTerminalActivaNoSeListaANadie() throws Exception {
        operadores("credencial-inventada").andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/terminal/operadores").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    // ---------- 3. ingreso ----------

    @Test
    void conElPinCorrectoSeAbreLaSesionDeTerminal() throws Exception {
        asignarPin(operador, "2580");
        loginPin(operador, "2580", Acceso.CREDENCIAL)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.usuario.rol").value("OPERADOR"))
                .andExpect(jsonPath("$.terminal.codigo").value("T-PRUEBA"));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_terminal WHERE usuario_id = ? AND fin IS NULL",
                Integer.class, operador)).isEqualTo(1);
    }

    @Test
    void elPinNoSirveFueraDeUnaTerminalActivaNiParaOtroOperador() throws Exception {
        asignarPin(operador, "2580");
        loginPin(operador, "2580", "credencial-inventada").andExpect(status().isForbidden());
        int otro = usuarios.save(new Usuario("pin.otro", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("OPERADOR").orElseThrow())).getId();
        loginPin(otro, "2580", Acceso.CREDENCIAL).andExpect(status().isUnauthorized());
    }

    // ---------- 4. bloqueo ----------

    @Test
    void cincoIntentosFallidosBloqueanElPinPeroNoLaContrasena() throws Exception {
        asignarPin(operador, "2580");
        for (int quedan = 4; quedan >= 1; quedan--) {
            loginPin(operador, "9999", Acceso.CREDENCIAL).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("PIN incorrecto. Te quedan " + quedan
                            + (quedan == 1 ? " intento" : " intentos")));
        }
        loginPin(operador, "9999", Acceso.CREDENCIAL).andExpect(status().isForbidden());
        // Bloqueado, ni el PIN correcto entra.
        loginPin(operador, "2580", Acceso.CREDENCIAL).andExpect(status().isForbidden());

        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"pin.operador\",\"password\":\"" + CLAVE + "\",\"terminal\":\""
                                + Acceso.CREDENCIAL + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void unPinNuevoQuitaElBloqueo() throws Exception {
        asignarPin(operador, "2580");
        for (int i = 0; i < AuthService.INTENTOS_DE_PIN; i++) {
            loginPin(operador, "9999", Acceso.CREDENCIAL);
        }
        asignarPin(operador, "3691").andExpect(status().isNoContent());
        loginPin(operador, "3691", Acceso.CREDENCIAL).andExpect(status().isOk());
    }

    // ---------- ayudas ----------

    private ResultActions asignarPin(int usuarioId, String pin) throws Exception {
        return mvc.perform(post("/api/v1/usuarios/" + usuarioId + "/pin").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"pin\":\"" + pin + "\"}"));
    }

    private ResultActions operadores(String credencial) throws Exception {
        return mvc.perform(post("/api/v1/auth/terminal/operadores").contentType(MediaType.APPLICATION_JSON)
                .content("{\"terminal\":\"" + credencial + "\"}"));
    }

    private ResultActions loginPin(int usuarioId, String pin, String credencial) throws Exception {
        return mvc.perform(post("/api/v1/auth/login-pin").contentType(MediaType.APPLICATION_JSON)
                .content("{\"terminal\":\"" + credencial + "\",\"usuarioId\":" + usuarioId + ",\"pin\":\"" + pin
                        + "\"}"));
    }
}
