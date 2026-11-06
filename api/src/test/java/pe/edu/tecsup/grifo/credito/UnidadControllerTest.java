package pe.edu.tecsup.grifo.credito;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.prueba.Escenario;

/** Padrón de unidades autorizadas de una empresa con línea de crédito (capas 1 y 2 de seguridad). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class UnidadControllerTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String admin;
    private int cliente;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        admin = Escenario.entrar(mvc, "v.admin");
        cliente = jdbc.queryForObject("INSERT INTO cliente (ruc, razon_social, limite_credito) "
                + "VALUES ('20601234565', 'Taxis de Prueba S.A.C.', 10000) RETURNING id", Integer.class);
    }

    private org.springframework.test.web.servlet.ResultActions registrar(String json) throws Exception {
        return mvc.perform(post("/api/v1/clientes/" + cliente + "/unidades").header("Authorization", "Bearer " + admin)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    @Test
    void adminRegistraUnaPlaca() throws Exception {
        registrar("{\"placa\":\"abc-123\",\"descripcion\":\"Toyota Yaris\",\"topePorCarga\":200,\"topePorDia\":300,"
                + "\"productos\":[" + e.producto + "]}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.placa").value("ABC123"))
                .andExpect(jsonPath("$.activa").value(true))
                .andExpect(jsonPath("$.topePorCarga").value(200))
                .andExpect(jsonPath("$.productos[0]").value(e.producto));
        mvc.perform(get("/api/v1/clientes/" + cliente + "/unidades").header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath("$[0].placa").value("ABC123"));
    }

    @Test
    void laPlacaSeNormaliza() {
        assertThat(Placas.normalizar(" ABC 123 ")).isEqualTo("ABC123");
        assertThat(Placas.normalizar("abc-123")).isEqualTo("ABC123");
        assertThat(Placas.normalizar("a1b-234")).isEqualTo("A1B234");
        assertThatThrownBy(() -> Placas.normalizar("AB-12")).isInstanceOf(ReglaDeNegocioException.class)
                .hasMessage("La placa debe tener 6 o 7 letras y números");
    }

    @Test
    void placaRepetidaEsConflicto() throws Exception {
        registrar("{\"placa\":\"ABC123\"}").andExpect(status().isCreated());
        registrar("{\"placa\":\"abc 123\"}").andExpect(status().isConflict());
    }

    @Test
    void seDaDeBajaSinBorrarla() throws Exception {
        String creada = registrar("{\"placa\":\"ABC123\"}").andReturn().getResponse().getContentAsString();
        int id = com.jayway.jsonpath.JsonPath.read(creada, "$.id");
        mvc.perform(put("/api/v1/clientes/" + cliente + "/unidades/" + id).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"placa\":\"ABC123\",\"activa\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activa").value(false));
    }

    @Test
    void operadorNoVeElPadron() throws Exception {
        String operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(get("/api/v1/clientes/" + cliente + "/unidades").header("Authorization", "Bearer " + operador))
                .andExpect(status().isForbidden());
    }
}
