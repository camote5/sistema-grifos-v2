package pe.edu.tecsup.grifo.despacho;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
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
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Pruebas de la consulta de despachos (GRIFO-38, v2). Criterios:
 * 1. Cada venta deja su despacho con manguera, trabajador, galones, precio y monto.
 * 2. Se filtran por día, manguera y trabajador.
 * 3. Ya no se registran despachos sueltos: nacen con la venta (POST /api/v1/ventas).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class DespachoControllerTest {

    private static final String BASE = "/api/v1/despachos";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private String operador;
    private String dueno;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        operador = Escenario.entrar(mvc, "v.operador");
        dueno = Escenario.entrar(mvc, "v.dueno");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":0}"));
    }

    @Test
    void cadaVentaDejaSuDespachoConTodosSusDatos() throws Exception {
        String venta = mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VentaJson.boleta().galones(e.manguera, "8").pago("EFECTIVO", "132.00").json()))
                .andReturn().getResponse().getContentAsString();
        int despacho = JsonPath.read(venta, "$.items[0].despachoId");

        mvc.perform(get(BASE + "/" + despacho).header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isla").value("V-I1"))
                .andExpect(jsonPath("$.surtidor").value("S1-IV-I1"))
                .andExpect(jsonPath("$.producto").value("Gasohol 90"))
                .andExpect(jsonPath("$.trabajador").value("Rosa Quispe"))
                .andExpect(jsonPath("$.galones").value(8.000))
                .andExpect(jsonPath("$.precioUnitario").value(16.50))
                .andExpect(jsonPath("$.monto").value(132.00));
    }

    @Test
    void seFiltranPorMangueraYPorDia() throws Exception {
        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", "16.50").json()));

        mvc.perform(get(BASE).param("mangueraId", String.valueOf(e.manguera)).header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get(BASE).param("mangueraId", String.valueOf(e.mangueraOtraIsla))
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get(BASE).param("fecha", "2020-01-01").param("mangueraId", String.valueOf(e.manguera))
                        .header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.length()").value(0));
    }

    @Test
    void yaNoSeRegistranDespachosSueltos() throws Exception {
        mvc.perform(post(BASE).header("Authorization", "Bearer " + operador).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"uuidDispositivo\":\"" + UUID.randomUUID() + "\",\"mangueraId\":" + e.manguera
                                + ",\"galones\":5}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void unDespachoInexistenteDevuelve404() throws Exception {
        mvc.perform(get(BASE + "/999999999").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isNotFound());
    }
}
