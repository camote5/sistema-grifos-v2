package pe.edu.tecsup.grifo.analisis;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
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
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.facturacion.PseSimulado;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.prueba.VentaJson;

/**
 * Pruebas del análisis de IA (v2, docs/v2/backend.md 4.9). Criterios:
 * 1. Solo la cuenta de servicio REPORTES registra; el administrador y el dueño leen.
 * 2. Cada evidencia debe existir en el reporte del periodo y valer lo mismo.
 * 3. El resumen no puede mencionar montos o volúmenes que no estén en el reporte.
 * 4. Repetir el análisis de un periodo lo reemplaza.
 *
 * El reporte del día tiene una venta: 10 galones por S/ 165.00.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class AnalisisIaControllerTest {

    private static final String BASE = "/api/v1/analisis-ia";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PseSimulado pse;

    private Escenario e;
    private String servicio;
    private String dueno;
    private final String hoy = LocalDate.now(Fechas.ZONA).toString();

    @BeforeEach
    void preparar() throws Exception {
        pse.reiniciar();
        e = Escenario.preparar(jdbc, passwordEncoder);
        jdbc.update("INSERT INTO usuario (username, password_hash, rol_id) VALUES ('v.ia', ?, "
                + "(SELECT id FROM rol WHERE codigo = 'REPORTES'))", passwordEncoder.encode(Escenario.CLAVE));
        String login = mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"v.ia\",\"password\":\"" + Escenario.CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString();
        servicio = JsonPath.read(login, "$.token");
        dueno = Escenario.entrar(mvc, "v.dueno");
        String operador = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/cajas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON).content("{\"montoInicial\":0}"));
        mvc.perform(post("/api/v1/ventas").header("Authorization", "Bearer " + operador)
                .contentType(MediaType.APPLICATION_JSON)
                .content(VentaJson.boleta().galones(e.manguera, "10").pago("EFECTIVO", "165.00").json()));
    }

    @Test
    void unAnalisisConEvidenciasCorrectasSeGuardaYElDuenoLoLee() throws Exception {
        long id = ((Number) JsonPath.read(registrar(servicio, "Se vendieron 165.00 soles en 10.000 galones.",
                        "/ventas/total", "165.00").andExpect(status().isCreated())
                .andExpect(jsonPath("$.hallazgos[0].evidencias[0].campo").value("/ventas/total"))
                .andReturn().getResponse().getContentAsString(), "$.id")).longValue();

        mvc.perform(get(BASE).param("periodo", hoy).param("estacionId", String.valueOf(e.estacion)).header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].modelo").value("claude-opus-5-5"));
    }

    @Test
    void unaEvidenciaQueNoCoincideConElReporteSeRechaza() throws Exception {
        registrar(servicio, "Ventas normales.", "/ventas/total", "200.00")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La evidencia /ventas/total dice 200.00, pero el reporte dice 165.00"));
        registrar(servicio, "Ventas normales.", "/ventas/propinas", "0")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("La evidencia /ventas/propinas no existe en el reporte"));
    }

    @Test
    void unaCifraInventadaEnElResumenSeRechaza() throws Exception {
        registrar(servicio, "Se vendieron 1,650.00 soles.", "/ventas/total", "165.00")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("El resumen menciona 1,650.00, que no es ningún dato del reporte"));
    }

    @Test
    void unHallazgoSinEvidenciasNoSeAcepta() throws Exception {
        String cuerpo = "{\"tipoPeriodo\":\"DIARIO\",\"periodo\":\"" + hoy + "\",\"estacionId\":" + e.estacion + ","
                + "\"modelo\":\"claude-opus-5-5\",\"resumen\":\"Día tranquilo.\",\"hallazgos\":[{\"tipo\":\"ALERTA\","
                + "\"severidad\":\"ALTA\",\"titulo\":\"Robo\",\"detalle\":\"Falta dinero\",\"evidencias\":[]}]}";
        mvc.perform(post(BASE).header("Authorization", "Bearer " + servicio).contentType(MediaType.APPLICATION_JSON)
                        .content(cuerpo))
                .andExpect(status().isBadRequest());
    }

    @Test
    void repetirElAnalisisDelPeriodoLoReemplaza() throws Exception {
        registrar(servicio, "Primero.", "/ventas/cantidad", "1").andExpect(status().isCreated());
        registrar(servicio, "Segundo.", "/ventas/cantidad", "1").andExpect(status().isCreated());
        mvc.perform(get(BASE).param("periodo", hoy).param("estacionId", String.valueOf(e.estacion)).header("Authorization", "Bearer " + dueno))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].resumen").value("Segundo."));
    }

    @Test
    void soloLaCuentaDeServicioRegistraYSoloLeeReportes() throws Exception {
        registrar(Escenario.entrar(mvc, "v.admin"), "x", "/ventas/cantidad", "1").andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/reportes/diario").header("Authorization", "Bearer " + servicio))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/ventas").header("Authorization", "Bearer " + servicio))
                .andExpect(status().isForbidden());
        mvc.perform(get(BASE).header("Authorization", "Bearer " + servicio)).andExpect(status().isForbidden());
    }

    private ResultActions registrar(String token, String resumen, String campo, String valor) throws Exception {
        String cuerpo = "{\"tipoPeriodo\":\"DIARIO\",\"periodo\":\"" + hoy + "\",\"estacionId\":" + e.estacion + ","
                + "\"modelo\":\"claude-opus-5-5\",\"resumen\":\"" + resumen + "\",\"hallazgos\":[{\"tipo\":\"ANOMALIA\","
                + "\"severidad\":\"MEDIA\",\"titulo\":\"Venta del día\",\"detalle\":\"Detalle\","
                + "\"evidencias\":[{\"campo\":\"" + campo + "\",\"valor\":\"" + valor + "\"}]}]}";
        return mvc.perform(post(BASE).header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON)
                .content(cuerpo));
    }
}
