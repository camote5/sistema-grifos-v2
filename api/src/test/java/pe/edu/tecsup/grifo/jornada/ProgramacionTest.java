package pe.edu.tecsup.grifo.jornada;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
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
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.prueba.Escenario;

/**
 * Programación de turnos (docs/v2/backend.md 4.14). Criterios:
 * 1. El administrador asigna Mañana, Tarde, Noche o descanso a cada trabajador por día y copia una semana.
 * 2. Un día ya trabajado o pasado no se cambia. 3. El dueño no programa ni consulta.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ProgramacionTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;

    private Escenario e;
    private int trabajador;
    private String admin;
    private LocalDate manana;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        trabajador = jdbc.queryForObject("SELECT trabajador_id FROM usuario WHERE id = ?", Integer.class, e.operador);
        admin = JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"v.admin\",\"password\":\"" + Escenario.CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString(), "$.token");
        manana = LocalDate.now(Fechas.ZONA).plusDays(1);
    }

    @Test
    void elAdministradorProgramaYQuitaUnDia() throws Exception {
        asignar(admin, manana, "1").andExpect(status().isOk());
        dia(manana).andExpect(jsonPath(celda(manana) + ".turno").value(Matchers.contains("Mañana")))
                .andExpect(jsonPath(celda(manana) + ".turnoId").value(Matchers.contains(1)));

        asignar(admin, manana, "null").andExpect(status().isOk());
        dia(manana).andExpect(jsonPath(celda(manana) + ".turno").value(Matchers.contains(Matchers.nullValue())));
    }

    @Test
    void copiarSemanaNoPisaDiasTrabajados() throws Exception {
        LocalDate origen = LocalDate.now(Fechas.ZONA).with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        LocalDate destino = origen.plusWeeks(1);
        programar(origen, 1);
        programar(origen.plusDays(1), 2);
        programar(destino.plusDays(1), 3);
        jornadaEl(destino.plusDays(1));

        mvc.perform(post("/api/v1/programacion/copiar-semana").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"desde\":\"" + destino + "\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/programacion").param("desde", destino.toString())
                        .param("hasta", destino.plusDays(6).toString()).header("Authorization", "Bearer " + admin))
                .andExpect(jsonPath(celda(destino) + ".turnoId").value(Matchers.contains(1)))
                .andExpect(jsonPath(celda(destino.plusDays(1)) + ".turnoId").value(Matchers.contains(3)))
                .andExpect(jsonPath(celda(destino.plusDays(1)) + ".trabajada").value(Matchers.contains(true)));
    }

    @Test
    void copiarSemanaPideUnLunes() throws Exception {
        LocalDate martes = LocalDate.now(Fechas.ZONA).with(TemporalAdjusters.next(DayOfWeek.TUESDAY));
        mvc.perform(post("/api/v1/programacion/copiar-semana").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"desde\":\"" + martes + "\"}"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void noSeCambiaUnDiaYaTrabajado() throws Exception {
        programar(manana, 1);
        jornadaEl(manana);
        asignar(admin, manana, "2").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(Matchers.containsString("ya se trabajó")));
    }

    /** Una falta justificada de ayer se corrige: con motivo, y queda en el historial de cambios. */
    @Test
    void unDiaPasadoSinJornadaSeCorrigeConMotivoYQuedaEnElHistorial() throws Exception {
        LocalDate ayer = LocalDate.now(Fechas.ZONA).minusDays(1);
        programar(ayer, 1);
        asignar(admin, ayer, "null").andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value(Matchers.containsString("motivo")));
        mvc.perform(put("/api/v1/programacion").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trabajadorId\":" + trabajador + ",\"fecha\":\"" + ayer + "\",\"turnoId\":null,"
                                + "\"motivo\":\"Descanso médico con certificado\"}"))
                .andExpect(status().isOk());
        dia(ayer).andExpect(jsonPath(celda(ayer) + ".turno").value(Matchers.contains(Matchers.nullValue())));
        org.assertj.core.api.Assertions.assertThat(jdbc.queryForObject("SELECT descripcion FROM historial_configuracion "
                + "WHERE entidad = 'PROGRAMA' AND entidad_id = ?", String.class, trabajador))
                .contains("Descanso médico con certificado");
    }

    /** El dueño no ve los cambios de la programación del personal en el historial de cambios (4.14). */
    @Test
    void elDuenoNoVeLaProgramacionEnElHistorial() throws Exception {
        LocalDate ayer = LocalDate.now(Fechas.ZONA).minusDays(1);
        mvc.perform(put("/api/v1/programacion").header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"trabajadorId\":" + trabajador + ",\"fecha\":\"" + ayer + "\",\"turnoId\":1,"
                                + "\"motivo\":\"Cubrió un turno no programado\"}"))
                .andExpect(status().isOk());
        String dueno = Escenario.entrar(mvc, "v.dueno");
        mvc.perform(get("/api/v1/historial-configuracion").header("Authorization", "Bearer " + dueno))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entidad == 'PROGRAMA')]").isEmpty());
        mvc.perform(get("/api/v1/historial-configuracion").param("entidad", "PROGRAMA")
                .header("Authorization", "Bearer " + dueno)).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/historial-configuracion").param("entidad", "PROGRAMA")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.entidad == 'PROGRAMA')].descripcion")
                        .value(Matchers.contains(Matchers.containsString("Cubrió un turno no programado"))));
    }

    @Test
    void losTurnosDeLaCuadriculaLosDaLaApi() throws Exception {
        mvc.perform(get("/api/v1/programacion/turnos").header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].nombre").value(Matchers.contains("Mañana", "Tarde", "Noche")))
                .andExpect(jsonPath("$[0].horaInicio").value("06:00:00"))
                .andExpect(jsonPath("$[2].horaFin").value("06:00:00"));
    }

    @Test
    void elDuenoNoProgramaNiConsulta() throws Exception {
        String dueno = Escenario.entrar(mvc, "v.dueno");
        asignar(dueno, manana, "1").andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/programacion").param("desde", manana.toString()).param("hasta", manana.toString())
                .header("Authorization", "Bearer " + dueno)).andExpect(status().isForbidden());
    }

    // ---------- utilidades ----------

    private String celda(LocalDate fecha) {
        return "$[?(@.trabajadorId == " + trabajador + ")].dias[?(@.fecha == '" + fecha + "')]";
    }

    private ResultActions dia(LocalDate fecha) throws Exception {
        return mvc.perform(get("/api/v1/programacion").param("desde", fecha.toString()).param("hasta", fecha.toString())
                .header("Authorization", "Bearer " + admin)).andExpect(status().isOk());
    }

    private ResultActions asignar(String token, LocalDate fecha, String turno) throws Exception {
        return mvc.perform(put("/api/v1/programacion").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"trabajadorId\":" + trabajador + ",\"fecha\":\"" + fecha + "\",\"turnoId\":" + turno + "}"));
    }

    private void programar(LocalDate fecha, int turno) {
        jdbc.update("INSERT INTO programacion_turno (trabajador_id, fecha, turno_id, registrado_por) VALUES (?, ?, ?, ?)",
                trabajador, fecha, turno, e.admin);
    }

    private void jornadaEl(LocalDate fecha) {
        jdbc.update("INSERT INTO asistencia (trabajador_id, fecha, turno_id, hora_entrada, hora_salida, estado, cierre) "
                + "VALUES (?, ?, 1, now(), now(), 'CERRADA', 'TRABAJADOR')", trabajador, fecha);
    }
}
