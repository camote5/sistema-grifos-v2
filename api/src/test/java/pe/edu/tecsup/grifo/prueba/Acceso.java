package pe.edu.tecsup.grifo.prueba;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import pe.edu.tecsup.grifo.comun.Secretos;

/**
 * Inicio de sesión en las pruebas (v2). Un OPERADOR solo entra desde una terminal registrada, así
 * que las pruebas usan una terminal de prueba de la estación E01, activada con CREDENCIAL.
 */
public final class Acceso {

    public static final String CREDENCIAL = "credencial-de-la-terminal-de-prueba";

    /** Id de la estación principal E01: la migración V2 la crea antes que cualquier otra. */
    public static final short E01 = 1;

    private Acceso() {
    }

    /** Registra la terminal de prueba si aún no existe y devuelve su id. */
    public static int terminal(JdbcTemplate jdbc) {
        String hash = Secretos.sha256(CREDENCIAL);
        jdbc.update("""
                INSERT INTO terminal (estacion_id, codigo, nombre, credencial_hash, activada_en)
                SELECT id, 'T-PRUEBA', 'Terminal de prueba', ?, now() FROM estacion WHERE codigo = 'E01'
                ON CONFLICT DO NOTHING""", hash);
        return jdbc.queryForObject("SELECT id FROM terminal WHERE credencial_hash = ?", Integer.class, hash);
    }

    /** Inicia sesión desde la terminal de prueba y devuelve el token. */
    public static String token(MockMvc mvc, JdbcTemplate jdbc, String username, String clave) throws Exception {
        terminal(jdbc);
        String respuesta = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + clave + "\",\"terminal\":\""
                                + CREDENCIAL + "\"}"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(respuesta, "$.token");
    }
}
