package pe.edu.tecsup.grifo.central;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Base de las pruebas HTTP de ms-central: tablas vacías y un dueño («dueno» / «clave-del-dueno») ya creado. */
@SpringBootTest
@AutoConfigureMockMvc
public abstract class PruebaCentral {

    protected static final JsonMapper JSON = JsonMapper.builder().build();
    protected static final String CELDA = "X-Grifo-Celda";
    protected static final String CLAVE = "X-Grifo-Celda-Clave";
    private static final String[] CONSOLIDADO = {"estacion", "usuario", "operador", "terminal", "turno", "turno_caja",
            "venta", "venta_detalle", "pago_venta", "producto", "despacho", "manguera", "surtidor", "isla",
            "serie_comprobante", "comprobante", "tanque"};

    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected PasswordEncoder claves;
    @Autowired protected io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry cortacircuitos;

    /** El contexto se reutiliza: una prueba que simula una caída no debe dejarle un cortacircuito abierto a la siguiente. */
    @BeforeEach
    void cortacircuitosCerrados() {
        cortacircuitos.getAllCircuitBreakers().forEach(io.github.resilience4j.circuitbreaker.CircuitBreaker::reset);
    }

    @BeforeEach
    void baseLimpia() {
        for (String tabla : CONSOLIDADO) {
            jdbc.execute("DELETE FROM consolidado." + tabla);
        }
        jdbc.execute("DELETE FROM orden");
        jdbc.execute("DELETE FROM sede");
        jdbc.execute("DELETE FROM dueno");
        jdbc.update("INSERT INTO dueno (username, nombre, password_hash) VALUES ('dueno', 'Dueño de prueba', ?)",
                claves.encode("clave-del-dueno"));
    }

    protected JsonNode json(String cuerpo) {
        return JSON.readTree(cuerpo);
    }

    /** «Bearer <token>» del dueño de prueba. */
    protected String dueno() throws Exception {
        String cuerpo = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"dueno\",\"password\":\"clave-del-dueno\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return "Bearer " + json(cuerpo).get("token").asString();
    }

    /** Registra una sede y devuelve su clave (solo se entrega aquí). */
    protected String sede(String codigo) throws Exception {
        String cuerpo = mvc.perform(post("/api/v1/sedes").header("Authorization", dueno())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"codigo\":\"" + codigo + "\",\"nombre\":\"Sede " + codigo + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json(cuerpo).get("clave").asString();
    }
}
