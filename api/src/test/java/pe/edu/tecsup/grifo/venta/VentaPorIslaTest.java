package pe.edu.tecsup.grifo.venta;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import org.hamcrest.Matchers;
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
import pe.edu.tecsup.grifo.comun.Secretos;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Venta por isla con terminales numeradas (V14, docs/v2/backend.md 4.1). Criterios:
 * 1. Las dos terminales de una isla venden con cualquier manguera de esa isla.
 * 2. Ninguna terminal vende con una manguera de otra isla, y su panel solo muestra las de su isla.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class VentaPorIslaTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private int mangueraIsla1;
    private int mangueraIsla2;

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder);
        jdbc.queryForList("SELECT asegurar_islas(?::smallint, 2::smallint)", e.estacion);
        mangueraIsla1 = manguera(1, "VP-S1");
        mangueraIsla2 = manguera(2, "VP-S2");
        for (int numero : new int[] {1, 2}) {
            jdbc.update("UPDATE terminal SET credencial_hash = ?, activada_en = now() WHERE estacion_id = ? AND numero = ?",
                    Secretos.sha256(credencial(numero)), e.estacion, numero);
        }
    }

    @Test
    void laTerminalNoVendeConMangueraDeOtraIsla() throws Exception {
        String token = entrarConCaja("v.operador", 1);
        vender(token, mangueraIsla2).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(
                        "La manguera 1 del surtidor VP-S2 es de la isla I-02; esta terminal atiende la isla I-01"));
    }

    @Test
    void lasDosTerminalesDeLaIslaVendenConSusMangueras() throws Exception {
        vender(entrarConCaja("v.operador", 1), mangueraIsla1).andExpect(status().isCreated());
        vender(entrarConCaja("v.operador2", 2), mangueraIsla1).andExpect(status().isCreated());
    }

    @Test
    void elPanelDeLaTerminalSoloMuestraSuIsla() throws Exception {
        mvc.perform(get("/api/v1/terminales/actual").header("Authorization", "Bearer " + entrarConCaja("v.operador", 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.surtidores[*].mangueras[*].mangueraId", Matchers.contains(mangueraIsla1)))
                .andExpect(jsonPath("$.surtidores[*].isla", Matchers.everyItem(Matchers.is("I-01"))));
    }

    // ---------- utilidades ----------

    private int manguera(int numeroDeIsla, String surtidor) {
        int isla = jdbc.queryForObject("SELECT id FROM isla WHERE estacion_id = ? AND numero = ?", Integer.class,
                e.estacion, numeroDeIsla);
        int idSurtidor = jdbc.queryForObject("INSERT INTO surtidor (isla_id, codigo) VALUES (?, ?) RETURNING id",
                Integer.class, isla, surtidor);
        return jdbc.queryForObject("INSERT INTO manguera (surtidor_id, tanque_id, numero) VALUES (?, ?, 1) RETURNING id",
                Integer.class, idSurtidor, e.tanque);
    }

    private String credencial(int numero) {
        return "credencial-venta-por-isla-" + numero;
    }

    private String entrarConCaja(String username, int terminal) throws Exception {
        String token = JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + Escenario.CLAVE
                                + "\",\"terminal\":\"" + credencial(terminal) + "\"}"))
                .andReturn().getResponse().getContentAsString(), "$.token");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":0}"))
                .andExpect(status().isCreated());
        return token;
    }

    private ResultActions vender(String token, int manguera) throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.boleta().galones(manguera, "1").pago("EFECTIVO", "16.50").json()));
    }
}
