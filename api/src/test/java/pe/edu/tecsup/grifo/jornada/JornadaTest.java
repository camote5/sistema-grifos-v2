package pe.edu.tecsup.grifo.jornada;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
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
import pe.edu.tecsup.grifo.turno.Turno;
import pe.edu.tecsup.grifo.turno.TurnoRepository;

/**
 * Ciclo de la jornada y sesión única (docs/v2/backend.md 4.14). Criterios:
 * 1. Al iniciar sesión un operador se abre su jornada, con el turno programado si lo hay.
 * 2. Una cuenta no tiene dos sesiones vigentes; una sesión vencida no cuenta y la jornada sigue.
 * 3. «Cerrar turno» cierra sesión y jornada; «Salir» no. Un turno olvidado se cierra solo.
 * 4. El administrador corrige con motivo; el dueño no. Sin trabajador o siendo administrador no hay jornada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class JornadaTest {

    private static final String MENSAJE_DOBLE = "Tu cuenta ya tiene una sesión abierta en la terminal V-T1. "
            + "Ciérrala o pide al administrador que la libere.";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private TurnoRepository turnos;
    @Autowired
    private JornadaService servicio;
    @PersistenceContext
    private EntityManager em;

    private Escenario e;
    private int trabajador;

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder);
        trabajador = jdbc.queryForObject("SELECT trabajador_id FROM usuario WHERE id = ?", Integer.class, e.operador);
    }

    // ---------- 1. abrir ----------

    @Test
    void alIniciarSesionSeAbreLaJornadaDelTurnoProgramado() throws Exception {
        Turno turno = turnoDeAhora();
        programar(fechaDelTurno(turno), turno);
        String token = Escenario.entrar(mvc, "v.operador");

        actual(token).andExpect(status().isOk())
                .andExpect(jsonPath("$.programada").value(true))
                .andExpect(jsonPath("$.turno").value(turno.getNombre()))
                .andExpect(jsonPath("$.fecha").value(fechaDelTurno(turno).toString()))
                .andExpect(jsonPath("$.estado").value("ABIERTA"))
                .andExpect(jsonPath("$.entrada").value(org.hamcrest.Matchers.endsWith("-05:00")));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_terminal s JOIN asistencia a ON a.id = s.asistencia_id "
                + "WHERE a.trabajador_id = ?", Integer.class, trabajador)).isEqualTo(1);
    }

    @Test
    void sinProgramacionLaJornadaEsNoProgramada() throws Exception {
        String token = Escenario.entrar(mvc, "v.operador");
        actual(token).andExpect(status().isOk())
                .andExpect(jsonPath("$.programada").value(false))
                .andExpect(jsonPath("$.turno").value(turnoDeAhora().getNombre()))
                .andExpect(jsonPath("$.minutosFalta").value(0));
    }

    // ---------- 2. sesión única ----------

    @Test
    void unaCuentaNoPuedeTenerDosSesionesVigentes() throws Exception {
        Escenario.entrar(mvc, "v.operador");
        login("v.operador").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value(MENSAJE_DOBLE));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_terminal WHERE usuario_id = ?", Integer.class,
                e.operador)).isEqualTo(1);
    }

    @Test
    void trasVencerElTokenPuedeVolverAEntrarYSigueLaMismaJornada() throws Exception {
        Escenario.entrar(mvc, "v.operador");
        retroceder(9 * 60);

        String token = Escenario.entrar(mvc, "v.operador");
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM asistencia WHERE trabajador_id = ?", Integer.class,
                trabajador)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_terminal WHERE usuario_id = ? AND motivo_fin = 'VENCIDA' "
                + "AND fin = inicio + interval '8 hours'", Integer.class, e.operador)).isEqualTo(1);
        // La sesión vencida suma sus 8 h y no más; la nueva recién empieza.
        int trabajados = JsonPath.read(actual(token).andReturn().getResponse().getContentAsString(), "$.minutosTrabajados");
        assertThat(trabajados).isBetween(480, 481);
    }

    /** Al aprobarse un ingreso, /auth/renovar da un token de 8 h desde ese momento: la sesión vale hasta entonces. */
    @Test
    void trasRenovarElTokenLaSesionSigueVigenteHastaSuNuevoVencimiento() throws Exception {
        String token = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/auth/renovar").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());
        // La sesión empezó hace 9 h, pero su token se renovó recién: sigue vigente.
        em.flush();
        jdbc.update("UPDATE sesion_terminal SET inicio = inicio - interval '9 hours' WHERE usuario_id = ?", e.operador);
        em.clear();

        login("v.operador").andExpect(status().isForbidden()).andExpect(jsonPath("$.detail").value(MENSAJE_DOBLE));
    }

    @Test
    void unIngresoRechazadoNoCuentaYLaJornadaVaciaSeDescarta() throws Exception {
        String respuesta = login("v.operador").andReturn().getResponse().getContentAsString();
        long sesion = ((Number) JsonPath.read(respuesta, "$.terminal.sesionId")).longValue();
        em.flush();
        jdbc.update("UPDATE sesion_terminal SET estado = 'PENDIENTE' WHERE id = ?", sesion);
        em.clear();

        mvc.perform(post("/api/v1/terminales/sesiones/" + sesion + "/rechazar")
                        .header("Authorization", "Bearer " + Escenario.entrar(mvc, "v.dueno"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"No es su turno\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/terminales/sesiones/" + sesion + "/rechazar")
                        .header("Authorization", "Bearer " + tokenDeAdmin())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"motivo\":\"No es su turno\"}"))
                .andExpect(status().isOk());
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM asistencia WHERE trabajador_id = ?", Integer.class,
                trabajador)).isZero();
    }

    // ---------- 3. cerrar ----------

    @Test
    void cerrarTurnoCierraLaSesionYLaJornada() throws Exception {
        Turno turno = turnoDeAhora();
        programar(fechaDelTurno(turno), turno);
        String token = Escenario.entrar(mvc, "v.operador");

        mvc.perform(post("/api/v1/jornadas/actual/cierre").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.estado").value("CERRADA"))
                .andExpect(jsonPath("$.cierre").value("TRABAJADOR"))
                .andExpect(jsonPath("$.salida").isNotEmpty());
        em.flush();
        assertThat(jdbc.queryForObject("SELECT motivo_fin FROM sesion_terminal WHERE usuario_id = ?", String.class,
                e.operador)).isEqualTo("SALIDA");
        // Para volver a trabajar abre una jornada nueva.
        Escenario.entrar(mvc, "v.operador");
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM asistencia WHERE trabajador_id = ?", Integer.class,
                trabajador)).isEqualTo(2);
    }

    @Test
    void salirNoCierraLaJornada() throws Exception {
        String token = Escenario.entrar(mvc, "v.operador");
        mvc.perform(post("/api/v1/auth/salir").header("Authorization", "Bearer " + token))
                .andExpect(status().isNoContent());
        em.flush();
        assertThat(jdbc.queryForObject("SELECT estado FROM asistencia WHERE trabajador_id = ?", String.class,
                trabajador)).isEqualTo("ABIERTA");

        Escenario.entrar(mvc, "v.operador");
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM asistencia WHERE trabajador_id = ?", Integer.class,
                trabajador)).isEqualTo(1);
    }

    @Test
    void unTurnoOlvidadoSeCierraSoloComoSinCierre() throws Exception {
        Turno turno = turnoDeAhora();
        programar(fechaDelTurno(turno), turno);
        Escenario.entrar(mvc, "v.operador");
        em.flush();

        servicio.cerrarOlvidadas(Fechas.ahora().plusHours(12));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT cierre FROM asistencia WHERE trabajador_id = ?", String.class,
                trabajador)).isEqualTo("SIN_CIERRE");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM asistencia a JOIN sesion_terminal s ON s.asistencia_id = a.id "
                + "WHERE a.trabajador_id = ? AND s.motivo_fin = 'VENCIDA' AND a.hora_salida = s.fin "
                + "AND s.fin = s.inicio + interval '8 hours'", Integer.class, trabajador)).isEqualTo(1);
    }

    @Test
    void unaJornadaConSesionVigenteNoSeCierraSola() throws Exception {
        Escenario.entrar(mvc, "v.operador");
        em.flush();
        servicio.cerrarOlvidadas(Fechas.ahora().plusHours(1));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT estado FROM asistencia WHERE trabajador_id = ?", String.class,
                trabajador)).isEqualTo("ABIERTA");
    }

    // ---------- 4. corregir y quién tiene jornada ----------

    @Test
    void elAdministradorCorrigeConMotivoYSeRecalcula() throws Exception {
        int jornada = jornadaOlvidadaDel29();
        String admin = tokenDeAdmin();

        corregir(admin, jornada, "").andExpect(status().isBadRequest());
        corregir(admin, jornada, "Olvidó cerrar turno; las cámaras muestran su salida a las 14:00")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cierre").value("ADMINISTRADOR"))
                .andExpect(jsonPath("$.minutosTrabajados").value(480))
                .andExpect(jsonPath("$.minutosFalta").value(0))
                .andExpect(jsonPath("$.motivoCorreccion").value("Olvidó cerrar turno; las cámaras muestran su salida a las 14:00"));
        em.flush();
        assertThat(jdbc.queryForObject("SELECT cerrada_por FROM asistencia WHERE id = ?", Integer.class, jornada))
                .isEqualTo(e.admin);
    }

    @Test
    void elDuenoNoCorrigeJornadas() throws Exception {
        int jornada = jornadaOlvidadaDel29();
        corregir(Escenario.entrar(mvc, "v.dueno"), jornada, "Cambio").andExpect(status().isForbidden());
    }

    @Test
    void unOperadorSinTrabajadorNoAbreJornada() throws Exception {
        jdbc.update("INSERT INTO usuario (username, password_hash, rol_id) VALUES ('v.suelto', ?, "
                + "(SELECT id FROM rol WHERE codigo = 'OPERADOR'))", passwordEncoder.encode(Escenario.CLAVE));
        String token = Escenario.entrar(mvc, "v.suelto");
        actual(token).andExpect(status().isNotFound());
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_terminal s JOIN usuario u ON u.id = s.usuario_id "
                + "WHERE u.username = 'v.suelto' AND s.asistencia_id IS NULL", Integer.class)).isEqualTo(1);
    }

    @Test
    void elAdministradorEnUnaTerminalNoAbreJornada() throws Exception {
        Escenario.entrar(mvc, "v.admin");
        em.flush();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM sesion_terminal WHERE usuario_id = ? AND asistencia_id IS NULL",
                Integer.class, e.admin)).isEqualTo(1);
    }

    // ---------- utilidades ----------

    private Turno turnoDeAhora() {
        LocalTime hora = LocalTime.now(Fechas.ZONA);
        return turnos.findAll().stream().filter(t -> t.incluye(hora)).findFirst().orElseThrow();
    }

    /** La fecha de un turno es la del día en que empieza: la Noche después de medianoche es de ayer. */
    private static LocalDate fechaDelTurno(Turno turno) {
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        boolean cruza = turno.getHoraFin().isBefore(turno.getHoraInicio());
        return cruza && LocalTime.now(Fechas.ZONA).isBefore(turno.getHoraFin()) ? hoy.minusDays(1) : hoy;
    }

    private void programar(LocalDate fecha, Turno turno) {
        jdbc.update("INSERT INTO programacion_turno (trabajador_id, fecha, turno_id, registrado_por) VALUES (?, ?, ?, ?)",
                trabajador, fecha, turno.getId(), e.admin);
    }

    /** Lleva al pasado la sesión y la jornada del operador, como si hubieran pasado esos minutos. */
    private void retroceder(int minutos) {
        em.flush();
        jdbc.update("UPDATE sesion_terminal SET inicio = inicio - make_interval(mins => ?), "
                + "vence_en = vence_en - make_interval(mins => ?) WHERE usuario_id = ?", minutos, minutos, e.operador);
        jdbc.update("UPDATE asistencia SET hora_entrada = hora_entrada - make_interval(mins => ?) WHERE trabajador_id = ?",
                minutos, trabajador);
        em.clear();
    }

    /** Jornada del 29/10 programada 06:00–14:00 que quedó SIN_CIERRE con una sesión de 06:00 a 10:00. */
    private int jornadaOlvidadaDel29() {
        OffsetDateTime seis = LocalDate.of(2026, 10, 29).atTime(6, 0).atZone(Fechas.ZONA).toOffsetDateTime();
        int jornada = jdbc.queryForObject("""
                INSERT INTO asistencia (trabajador_id, fecha, turno_id, hora_entrada, hora_salida, programada,
                    programado_inicio, programado_fin, estado, cierre, minutos_trabajados, minutos_falta)
                VALUES (?, '2026-10-29', 1, ?, ?, true, ?, ?, 'CERRADA', 'SIN_CIERRE', 240, 240) RETURNING id""",
                Integer.class, trabajador, seis, seis.plusHours(4), seis, seis.plusHours(8));
        jdbc.update("INSERT INTO sesion_terminal (usuario_id, terminal_id, inicio, fin, motivo_fin, estado, asistencia_id) "
                + "VALUES (?, ?, ?, ?, 'VENCIDA', 'APROBADA', ?)", e.operador, e.terminal, seis, seis.plusHours(4), jornada);
        return jornada;
    }

    private ResultActions corregir(String token, int jornada, String motivo) throws Exception {
        return mvc.perform(put("/api/v1/jornadas/" + jornada).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"entrada\":\"2026-10-29T06:00:00-05:00\",\"salida\":\"2026-10-29T14:00:00-05:00\","
                        + "\"motivo\":\"" + motivo + "\"}"));
    }

    private ResultActions actual(String token) throws Exception {
        return mvc.perform(get("/api/v1/jornadas/actual").header("Authorization", "Bearer " + token));
    }

    private ResultActions login(String username) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"" + username + "\",\"password\":\"" + Escenario.CLAVE
                        + "\",\"terminal\":\"credencial-terminal-de-playa-v\"}"));
    }

    /** El administrador sin terminal: así su ingreso no ocupa la cuenta de una terminal. */
    private String tokenDeAdmin() throws Exception {
        return JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"v.admin\",\"password\":\"" + Escenario.CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString(), "$.token");
    }
}
