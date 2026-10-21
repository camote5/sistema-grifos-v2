package pe.edu.tecsup.grifo.usuario;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * Pruebas de la gestión de cuentas (v2). Criterios:
 * 1. Un OPERADOR se crea vinculado a un trabajador activo que no tenga otra cuenta.
 * 2. La cuenta de servicio REPORTES no se vincula a ninguna persona.
 * 3. El administrador no puede desactivarse ni quitarse el rol, y siempre queda uno activo.
 * 4. Desactivar una cuenta la saca de la terminal y su token deja de valer de inmediato.
 * 5. Cada uno cambia su contraseña sabiendo la actual; el administrador puede restablecerla.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class UsuarioControllerTest {

    private static final String BASE = "/api/v1/usuarios";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String admin;
    private int trabajadorLibre;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
        trabajadorLibre = jdbc.queryForObject("INSERT INTO trabajador (dni, nombres, apellidos) "
                + "VALUES ('97770001', 'Ana', 'Torres') RETURNING id", Integer.class);
    }

    // ---------- 1 y 2. alta según el rol ----------

    @Test
    void unOperadorSeCreaVinculadoASuTrabajador() throws Exception {
        crear("ana.torres", "OPERADOR", trabajadorLibre)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.username").value("ana.torres"))
                .andExpect(jsonPath("$.rol").value("OPERADOR"))
                .andExpect(jsonPath("$.trabajador").value("Ana Torres"))
                .andExpect(jsonPath("$.creadoEn").isNotEmpty())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(get("/api/v1/trabajadores/" + trabajadorLibre).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.username").value("ana.torres"));
    }

    /** Tabla de decisión: rol × trabajador vinculado. */
    @Test
    void lasReglasDelTrabajadorDependenDelRol() throws Exception {
        crear("sin.trabajador", "OPERADOR", null).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Un operador debe estar vinculado a un trabajador"));
        crear("la.ia", "REPORTES", trabajadorLibre).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La cuenta de servicio no se vincula a un trabajador"));
        crear("la.ia", "REPORTES", null).andExpect(status().isCreated());
        crear("un.dueno", "DUENO", null).andExpect(status().isCreated());
        crear("otro.admin", "ADMIN", null).andExpect(status().isCreated());
    }

    @Test
    void unTrabajadorTieneUnaSolaCuentaYDebeEstarActivo() throws Exception {
        crear("ana.torres", "OPERADOR", trabajadorLibre).andExpect(status().isCreated());
        crear("ana.dos", "OPERADOR", trabajadorLibre).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("El trabajador Ana Torres ya tiene la cuenta ana.torres"));
        jdbc.update("UPDATE trabajador SET activo = false WHERE dni = '98" + String.format("%02d",
                Math.abs("v".hashCode()) % 100) + "0002'");
        int inactivo = jdbc.queryForObject("SELECT id FROM trabajador WHERE activo = false AND nombres = 'Luis' "
                + "ORDER BY id DESC LIMIT 1", Integer.class);
        jdbc.update("UPDATE usuario SET trabajador_id = NULL WHERE trabajador_id = ?", inactivo);
        crear("luis.nuevo", "OPERADOR", inactivo).andExpect(status().isUnprocessableContent());
    }

    @Test
    void elUsuarioYElCorreoNoSeRepiten() throws Exception {
        crear("V.Operador", "DUENO", null).andExpect(status().isConflict());
    }

    // ---------- 3. protección del administrador ----------

    @Test
    void elAdministradorNoSePuedeDesactivarNiQuitarseElRol() throws Exception {
        editar(e.admin, "DUENO", null, true).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("No puedes desactivarte ni quitarte el rol de administrador"));
        editar(e.admin, "ADMIN", null, false).andExpect(status().isUnprocessableContent());
    }

    @Test
    void siempreQuedaUnAdministradorActivo() throws Exception {
        jdbc.update("UPDATE usuario SET activo = false WHERE id <> ? AND rol_id = (SELECT id FROM rol WHERE codigo = 'ADMIN')",
                e.admin);
        int otro = idDe(crear("otro.admin", "ADMIN", null));
        // otro.admin intenta desactivar a v.admin: quedarían dos activos → sí puede.
        String tokenOtro = loginSinTerminal("otro.admin");
        editarCon(tokenOtro, e.admin, "ADMIN", null, false).andExpect(status().isOk());
        // Ahora otro.admin es el único: v.admin ya no puede (está desactivado) y él no puede desactivarse.
        editarCon(tokenOtro, otro, "ADMIN", null, false).andExpect(status().isUnprocessableContent());
    }

    // ---------- 4. desactivar ----------

    @Test
    void desactivarUnaCuentaLaSacaDeLaTerminalYSuTokenDejaDeValer() throws Exception {
        String operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(get(BASE + "/" + e.operador).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.sesion.terminalCodigo").value("V-T1"));

        editar(e.operador, "OPERADOR", jdbc.queryForObject("SELECT trabajador_id FROM usuario WHERE id = ?",
                Integer.class, e.operador), false)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(false))
                .andExpect(jsonPath("$.sesion").isEmpty());
        mvc.perform(get("/api/v1/auth/yo").header("Authorization", "Bearer " + operador))
                .andExpect(status().isUnauthorized());
    }

    // ---------- 5. contraseñas ----------

    @Test
    void cadaUnoCambiaSuClaveSabiendoLaActual() throws Exception {
        String dueno = Escenario.entrar(mvc, "v.dueno");
        cambiarClave(dueno, "incorrecta", "nueva-clave-123").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La contraseña actual no es correcta"));
        cambiarClave(dueno, Escenario.CLAVE, "nueva-clave-123").andExpect(status().isNoContent());
        login("v.dueno", Escenario.CLAVE).andExpect(status().isUnauthorized());
        login("v.dueno", "nueva-clave-123").andExpect(status().isOk());
    }

    @Test
    void elAdministradorRestableceUnaClave() throws Exception {
        mvc.perform(post(BASE + "/" + e.dueno + "/clave").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"password\":\"temporal-123\"}"))
                .andExpect(status().isNoContent());
        login("v.dueno", "temporal-123").andExpect(status().isOk());
    }

    @Test
    void elListadoFiltraPorRolYTexto() throws Exception {
        mvc.perform(get(BASE).param("rol", "OPERADOR").param("q", "rosa").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].username").value("v.operador"))
                .andExpect(jsonPath("$[0].trabajador").value("Rosa Quispe"));
    }

    @Test
    void soloElAdministradorGestionaCuentas() throws Exception {
        mvc.perform(get(BASE).header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.dueno")))
                .andExpect(status().isForbidden());
    }

    // ---------- utilidades ----------

    private ResultActions crear(String username, String rol, Integer trabajador) throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"clave-segura-123\",\"rol\":\"" + rol + "\""
                        + (trabajador != null ? ",\"trabajadorId\":" + trabajador : "") + "}"));
    }

    private ResultActions editar(int id, String rol, Integer trabajador, boolean activo) throws Exception {
        return editarCon(admin, id, rol, trabajador, activo);
    }

    private ResultActions editarCon(String token, int id, String rol, Integer trabajador, boolean activo)
            throws Exception {
        return mvc.perform(put(BASE + "/" + id).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"rol\":\"" + rol + "\",\"activo\":" + activo
                        + (trabajador != null ? ",\"trabajadorId\":" + trabajador : "") + "}"));
    }

    private ResultActions cambiarClave(String token, String actual, String nueva) throws Exception {
        return mvc.perform(post("/api/v1/auth/clave").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"actual\":\"" + actual + "\",\"nueva\":\"" + nueva + "\"}"));
    }

    private ResultActions login(String username, String clave) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + clave + "\"}"));
    }

    private String loginSinTerminal(String username) throws Exception {
        return JsonPath.read(login(username, "clave-segura-123").andReturn().getResponse().getContentAsString(), "$.token");
    }

    private static int idDe(ResultActions resultado) throws Exception {
        return JsonPath.read(resultado.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
