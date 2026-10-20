package pe.edu.tecsup.grifo.trabajador;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Pruebas de la gestión de trabajadores (v2). Criterios:
 * 1. El administrador registra trabajadores con DNI único; sin fecha, ingresan hoy.
 * 2. Dar de baja a un trabajador desactiva su cuenta y lo saca de la terminal: ya no vende.
 * 3. El dueño consulta; el operador no.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class TrabajadorControllerTest {

    private static final String BASE = "/api/v1/trabajadores";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String admin;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
    }

    @Test
    void elAdministradorRegistraUnTrabajadorConDniUnico() throws Exception {
        crear("97770001", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nombreCompleto").value("Ana Torres"))
                .andExpect(jsonPath("$.fechaIngreso").value(LocalDate.now(Fechas.ZONA).toString()))
                .andExpect(jsonPath("$.activo").value(true))
                .andExpect(jsonPath("$.usuarioId").isEmpty());
        crear("97770001", null).andExpect(status().isConflict());
    }

    /** Valores límite del DNI y de la fecha de ingreso. */
    @ParameterizedTest(name = "DNI {0}, ingreso {1} → {2}")
    @CsvSource({
            "12345678, 2026-01-15, 201",
            "1234567,  ,           400",
            "123456789,,           400",
            "1234567A, ,           400",
            "87654321, 2999-01-01, 400",
    })
    void validaElDniYLaFechaDeIngreso(String dni, String fecha, int esperado) throws Exception {
        crear(dni, fecha).andExpect(status().is(esperado));
    }

    @Test
    void darDeBajaAlTrabajadorDesactivaSuCuentaYYaNoVende() throws Exception {
        String operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":0}"));
        int trabajador = jdbc.queryForObject("SELECT trabajador_id FROM usuario WHERE id = ?", Integer.class,
                e.operador);

        mvc.perform(put(BASE + "/" + trabajador).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nombres\":\"Rosa\",\"apellidos\":\"Quispe\",\"activo\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activo").value(false));

        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").json()))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/usuarios/" + e.operador).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$.activo").value(false))
                .andExpect(jsonPath("$.sesion").isEmpty());
    }

    @Test
    void elDuenoConsultaYElOperadorNo() throws Exception {
        mvc.perform(get(BASE).param("q", "quispe").header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.dueno")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.username == 'v.operador')].nombreCompleto").value("Rosa Quispe"));
        mvc.perform(get(BASE).header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.operador")))
                .andExpect(status().isForbidden());
    }

    private ResultActions crear(String dni, String fecha) throws Exception {
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + admin).contentType(MediaType.APPLICATION_JSON)
                .content("{\"dni\":\"" + dni + "\",\"nombres\":\"Ana\",\"apellidos\":\"Torres\",\"telefono\":\"987654321\""
                        + (fecha != null ? ",\"fechaIngreso\":\"" + fecha + "\"" : "") + "}"));
    }

    @SuppressWarnings("unused")
    private static int idDe(ResultActions r) throws Exception {
        return JsonPath.read(r.andReturn().getResponse().getContentAsString(), "$.id");
    }
}
