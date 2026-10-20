package pe.edu.tecsup.grifo.estacion;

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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Control remoto desde la app del dueño (prototipo "Monitor de estación"). Criterios:
 * 1. El dueño o el administrador bloquean una estación con un motivo; mientras dure no se vende ni
 *    se abren cajas. Al desbloquearla todo vuelve a funcionar.
 * 2. El dueño también cambia precios; el operador no.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class BloqueoYPreciosTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;

    private Escenario e;
    private String dueno;
    private String operador;

    @BeforeEach
    void preparar() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        dueno = Escenario.entrar(mvc, "v.dueno");
        operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":0}"));
    }

    @Test
    void elDuenoBloqueaLaEstacionYNoSeVendeHastaDesbloquearla() throws Exception {
        bloqueo(dueno, true, "Fuga en el tanque 2").andExpect(status().isOk())
                .andExpect(jsonPath("$.bloqueada").value(true))
                .andExpect(jsonPath("$.bloqueoMotivo").value("Fuga en el tanque 2"));

        vender().andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La estación " + e.estacionCodigo + " está bloqueada: Fuga en el tanque 2"));
        mvc.perform(get("/api/v1/terminales/actual").header("Authorization", "Bearer " + operador))
                .andExpect(jsonPath("$.estacionBloqueada").value(true));
        mvc.perform(get("/api/v1/monitoreo/estaciones/" + e.estacion).header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.bloqueada").value(true))
                .andExpect(jsonPath("$.alertas[0]").value("Estación bloqueada: Fuga en el tanque 2"));

        bloqueo(dueno, false, null).andExpect(status().isOk()).andExpect(jsonPath("$.bloqueada").value(false));
        vender().andExpect(status().isCreated());
    }

    @Test
    void bloquearExigeMotivoYElOperadorNoPuede() throws Exception {
        bloqueo(dueno, true, " ").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Indica el motivo del bloqueo"));
        bloqueo(operador, true, "x").andExpect(status().isForbidden());
    }

    @Test
    void elDuenoCambiaPreciosYElOperadorNo() throws Exception {
        mvc.perform(put("/api/v1/productos/" + e.producto + "/precio").header("Authorization", "Bearer " + dueno)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"precio\":17.10}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.precioVigente").value(17.10));
        mvc.perform(put("/api/v1/productos/" + e.producto + "/precio").header("Authorization", "Bearer " + operador)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"precio\":1}"))
                .andExpect(status().isForbidden());
        vender("17.10").andExpect(status().isCreated()).andExpect(jsonPath("$.items[0].precioUnitario").value(17.10));
    }

    private ResultActions bloqueo(String token, boolean bloquear, String motivo) throws Exception {
        return mvc.perform(post("/api/v1/estaciones/" + e.estacion + "/bloqueo").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"bloquear\":" + bloquear + (motivo != null ? ",\"motivo\":\"" + motivo + "\"" : "") + "}"));
    }

    private ResultActions vender() throws Exception {
        return vender("16.50");
    }

    private ResultActions vender(String monto) throws Exception {
        return mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.boleta().galones(e.manguera, "1").pago("EFECTIVO", monto).json()));
    }
}
