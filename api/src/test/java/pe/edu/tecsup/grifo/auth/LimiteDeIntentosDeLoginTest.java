package pe.edu.tecsup.grifo.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Límite de intentos del ingreso con contraseña (V23, docs/v2/backend.md 4.2). Criterios:
 * 1. Cinco contraseñas incorrectas seguidas bloquean ese nombre de usuario 15 minutos; bloqueado, ni la
 *    contraseña correcta entra. Cada fallo dice cuántos intentos quedan.
 * 2. Un ingreso correcto reinicia la cuenta de fallos; pasado el bloqueo se vuelve a entrar.
 * 3. Un usuario que no existe recibe exactamente las mismas respuestas: no se revela qué cuentas hay.
 * 4. El nombre se cuenta como lo busca el ingreso (sin mayúsculas ni espacios), los nombres imposibles
 *    (más de 40 caracteres) no se guardan y los registros viejos se limpian.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class LimiteDeIntentosDeLoginTest {

    private static final String CLAVE = "clave-segura-123";
    private static final String INCORRECTOS = "Usuario o contraseña incorrectos. ";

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

    @BeforeEach
    void preparar() {
        usuarios.save(new Usuario("lim.admin", null, passwordEncoder.encode(CLAVE),
                roles.findByCodigo("ADMIN").orElseThrow()));
    }

    // ---------- 1. bloqueo ----------

    @Test
    void cincoContrasenasIncorrectasBloqueanLaCuenta15Minutos() throws Exception {
        fallar("lim.admin", "Te quedan 4 intentos");
        fallar("lim.admin", "Te quedan 3 intentos");
        fallar("lim.admin", "Te quedan 2 intentos");
        fallar("lim.admin", "Te queda 1 intento");
        bloqueado(login("lim.admin", "otra-clave"), 15);
        // Bloqueado, ni la contraseña correcta entra.
        bloqueado(login("lim.admin", CLAVE), 15);
    }

    @Test
    void elBloqueoDiceLosMinutosQueFaltan() throws Exception {
        jdbc.update("INSERT INTO intento_login (username, intentos, bloqueado_hasta, actualizado_en) "
                + "VALUES ('lim.admin', 0, now() + interval '90 seconds', now())");
        bloqueado(login("lim.admin", CLAVE), 2);
        jdbc.update("UPDATE intento_login SET bloqueado_hasta = now() + interval '30 seconds'");
        login("lim.admin", CLAVE).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.detail").value("Demasiados intentos fallidos. Vuelve a intentar en 1 minuto"));
    }

    // ---------- 2. reinicio ----------

    @Test
    void pasadoElBloqueoSeVuelveAEntrarYNoQuedaRegistro() throws Exception {
        jdbc.update("INSERT INTO intento_login (username, intentos, bloqueado_hasta, actualizado_en) "
                + "VALUES ('lim.admin', 0, now() - interval '1 second', now() - interval '15 minutes')");
        login("lim.admin", CLAVE).andExpect(status().isOk());
        assertThat(registros("lim.admin")).isZero();
    }

    @Test
    void unIngresoCorrectoReiniciaLaCuentaDeFallos() throws Exception {
        fallar("lim.admin", "Te quedan 4 intentos");
        fallar("lim.admin", "Te quedan 3 intentos");
        login("lim.admin", CLAVE).andExpect(status().isOk());
        fallar("lim.admin", "Te quedan 4 intentos");
    }

    // ---------- 3. no revelar qué cuentas existen ----------

    @Test
    void unUsuarioQueNoExisteRecibeLasMismasRespuestas() throws Exception {
        fallar("lim.fantasma", "Te quedan 4 intentos");
        fallar("lim.fantasma", "Te quedan 3 intentos");
        fallar("lim.fantasma", "Te quedan 2 intentos");
        fallar("lim.fantasma", "Te queda 1 intento");
        bloqueado(login("lim.fantasma", "otra-clave"), 15);
        bloqueado(login("lim.fantasma", CLAVE), 15);
    }

    @Test
    void unUsuarioInactivoCuentaComoFallo() throws Exception {
        usuarios.findByUsername("lim.admin").orElseThrow().desactivar();
        fallar("lim.admin", CLAVE, "Te quedan 4 intentos");
    }

    // ---------- 4. el nombre y la limpieza ----------

    @Test
    void elNombreSeCuentaSinMayusculasNiEspacios() throws Exception {
        fallar("lim.admin", "Te quedan 4 intentos");
        fallar("  LIM.Admin ", "Te quedan 3 intentos");
        assertThat(registros("lim.admin")).isEqualTo(1);
    }

    @Test
    void unNombreImposibleNoSeGuarda() throws Exception {
        String largo = "x".repeat(41);
        for (int i = 0; i < 6; i++) {
            login(largo, "otra-clave").andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("Usuario o contraseña incorrectos"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM intento_login", Integer.class)).isZero();
    }

    @Test
    void losRegistrosViejosSeLimpianConElSiguienteFallo() throws Exception {
        jdbc.update("INSERT INTO intento_login (username, intentos, actualizado_en) "
                + "VALUES ('lim.viejo', 2, now() - interval '25 hours')");
        jdbc.update("INSERT INTO intento_login (username, intentos, actualizado_en) "
                + "VALUES ('lim.reciente', 2, now() - interval '23 hours')");
        fallar("lim.admin", "Te quedan 4 intentos");
        assertThat(registros("lim.viejo")).isZero();
        assertThat(registros("lim.reciente")).isEqualTo(1);
    }

    // ---------- ayudas ----------

    private void fallar(String username, String quedan) throws Exception {
        fallar(username, "otra-clave", quedan);
    }

    private void fallar(String username, String password, String quedan) throws Exception {
        login(username, password).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value(INCORRECTOS + quedan));
    }

    private static void bloqueado(ResultActions respuesta, int minutos) throws Exception {
        respuesta.andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.title").value("Demasiados intentos"))
                .andExpect(jsonPath("$.detail").value("Demasiados intentos fallidos. Vuelve a intentar en " + minutos
                        + " minutos"));
    }

    private ResultActions login(String username, String password) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}"));
    }

    private int registros(String username) {
        return jdbc.queryForObject("SELECT count(*) FROM intento_login WHERE username = ?", Integer.class, username);
    }
}
