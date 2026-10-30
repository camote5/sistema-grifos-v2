package pe.edu.tecsup.grifo.jornada;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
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
import pe.edu.tecsup.grifo.turno.Turno;
import pe.edu.tecsup.grifo.turno.TurnoRepository;

/**
 * Resumen por período y anomalías del personal (docs/v2/backend.md 4.14). Criterios:
 * 1. Suma las jornadas del período; un día programado sin jornada es falta solo cuando ya terminó su turno.
 * 2. Califica: destacado, con observaciones o en riesgo. 3. Detecta las anomalías. 4. El dueño no ve nada.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
class ResumenDePersonalTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private TurnoRepository turnos;

    private Escenario e;
    private int rosa;
    private int luis;
    private String admin;

    @BeforeEach
    void preparar() throws Exception {
        e = Escenario.preparar(jdbc, passwordEncoder);
        rosa = jdbc.queryForObject("SELECT trabajador_id FROM usuario WHERE id = ?", Integer.class, e.operador);
        luis = jdbc.queryForObject("SELECT trabajador_id FROM usuario WHERE id = ?", Integer.class, e.otroOperador);
        admin = JsonPath.read(mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"v.admin\",\"password\":\"" + Escenario.CLAVE + "\"}"))
                .andReturn().getResponse().getContentAsString(), "$.token");
    }

    // ---------- 1. resumen ----------

    @Test
    void sumaLasJornadasDelPeriodoYCuentaFaltas() throws Exception {
        for (int dia = 1; dia <= 3; dia++) {
            programar(rosa, octubre(dia), 1);
        }
        jornada(rosa, octubre(1), hora(1, 6, 0), hora(1, 14, 0), true, "TRABAJADOR", 480, 0, 0, 0);
        jornada(rosa, octubre(2), hora(2, 6, 20), hora(2, 14, 10), true, "TRABAJADOR", 470, 10, 20, 20);

        resumen("2026-10-01", "2026-10-15").andExpect(status().isOk())
                .andExpect(campo(rosa, "nombre").value(Matchers.contains("Rosa Quispe")))
                .andExpect(campo(rosa, "usuario").value(Matchers.contains("v.operador")))
                .andExpect(campo(rosa, "diasProgramados").value(Matchers.contains(3)))
                .andExpect(campo(rosa, "diasTrabajados").value(Matchers.contains(2)))
                .andExpect(campo(rosa, "diasFaltados").value(Matchers.contains(1)))
                .andExpect(campo(rosa, "minutosProgramados").value(Matchers.contains(1440)))
                .andExpect(campo(rosa, "minutosTrabajados").value(Matchers.contains(950)))
                .andExpect(campo(rosa, "minutosExtra").value(Matchers.contains(10)))
                .andExpect(campo(rosa, "minutosFalta").value(Matchers.contains(500)))
                .andExpect(campo(rosa, "minutosTardanza").value(Matchers.contains(20)))
                .andExpect(campo(rosa, "tardanzas").value(Matchers.contains(1)))
                .andExpect(campo(rosa, "promedioMinutosPorDia").value(Matchers.contains(475)))
                .andExpect(campo(rosa, "calificacion").value(Matchers.contains("CON_OBSERVACIONES")));

        mvc.perform(get("/api/v1/personal/" + rosa + "/jornadas").param("desde", "2026-10-01").param("hasta", "2026-10-15")
                        .header("Authorization", "Bearer " + admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[1].minutosTardanza").value(20));
    }

    @Test
    void unDiaProgramadoEnCursoNoEsFalta() throws Exception {
        LocalTime ahora = LocalTime.now(Fechas.ZONA);
        Turno turno = turnos.findAll().stream().filter(t -> t.incluye(ahora)).findFirst().orElseThrow();
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        LocalDate fecha = turno.getHoraFin().isBefore(turno.getHoraInicio()) && ahora.isBefore(turno.getHoraFin())
                ? hoy.minusDays(1) : hoy;
        programar(rosa, fecha, turno.getId());
        programar(rosa, fecha.plusDays(1), 1);

        resumen(fecha.toString(), fecha.plusDays(1).toString())
                .andExpect(campo(rosa, "diasProgramados").value(Matchers.contains(2)))
                .andExpect(campo(rosa, "diasFaltados").value(Matchers.contains(0)));
    }

    @Test
    void unaJornadaAbiertaSeResumeEnVivo() throws Exception {
        OffsetDateTime haceDosHoras = Fechas.ahora().minusHours(2);
        LocalDate fecha = haceDosHoras.atZoneSameInstant(Fechas.ZONA).toLocalDate();
        int jornada = jdbc.queryForObject("""
                INSERT INTO asistencia (trabajador_id, fecha, turno_id, hora_entrada, programada, estado)
                VALUES (?, ?, 1, ?, false, 'ABIERTA') RETURNING id""", Integer.class, rosa, fecha, haceDosHoras);
        jdbc.update("INSERT INTO sesion_terminal (usuario_id, terminal_id, inicio, estado, asistencia_id) "
                + "VALUES (?, ?, ?, 'APROBADA', ?)", e.operador, e.terminal, haceDosHoras, jornada);

        String cuerpo = resumen(fecha.toString(), fecha.toString()).andReturn().getResponse().getContentAsString();
        java.util.List<Integer> trabajados = JsonPath.read(cuerpo, "$[?(@.trabajadorId == " + rosa + ")].minutosTrabajados");
        org.assertj.core.api.Assertions.assertThat(trabajados.get(0)).isBetween(119, 121);
        String jornadas = mvc.perform(get("/api/v1/personal/" + rosa + "/jornadas").param("desde", fecha.toString())
                .param("hasta", fecha.toString()).header("Authorization", "Bearer " + admin))
                .andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat((Integer) JsonPath.read(jornadas, "$[0].minutosExtra")).isBetween(119, 121);
    }

    @Test
    void unaJornadaNoProgramadaFueraDelTurnoNoOcultaLaFalta() throws Exception {
        programar(rosa, octubre(11), 2); // Tarde 14–22, no vino
        jornada(rosa, octubre(11), hora(11, 6, 0), hora(11, 10, 0), false, "TRABAJADOR", 240, 240, 0, 0);
        programar(rosa, octubre(12), 1); // Mañana 06–14, la cubrió entrando 3 h antes (no programada)
        jornada(rosa, octubre(12), hora(12, 3, 0), hora(12, 11, 0), false, "TRABAJADOR", 480, 480, 0, 0);

        resumen("2026-10-11", "2026-10-12").andExpect(campo(rosa, "diasFaltados").value(Matchers.contains(1)));
    }

    @Test
    void unTurnoEnCursoCuentaSoloHastaAhora() throws Exception {
        LocalTime hora = LocalTime.now(Fechas.ZONA);
        Turno turno = turnos.findAll().stream().filter(t -> t.incluye(hora)).findFirst().orElseThrow();
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        LocalDate fecha = turno.getHoraFin().isBefore(turno.getHoraInicio()) && hora.isBefore(turno.getHoraFin())
                ? hoy.minusDays(1) : hoy;
        OffsetDateTime inicio = fecha.atTime(turno.getHoraInicio()).atZone(Fechas.ZONA).toOffsetDateTime();
        OffsetDateTime fin = inicio.plusHours(8);
        programar(rosa, fecha, turno.getId());
        int jornada = jdbc.queryForObject("""
                INSERT INTO asistencia (trabajador_id, fecha, turno_id, hora_entrada, programada, programado_inicio,
                    programado_fin, estado) VALUES (?, ?, ?, ?, true, ?, ?, 'ABIERTA') RETURNING id""", Integer.class,
                rosa, fecha, turno.getId(), inicio, inicio, fin);
        jdbc.update("INSERT INTO sesion_terminal (usuario_id, terminal_id, inicio, estado, asistencia_id) "
                + "VALUES (?, ?, ?, 'APROBADA', ?)", e.operador, e.terminal, inicio, jornada);

        String cuerpo = resumen(fecha.toString(), fecha.toString()).andReturn().getResponse().getContentAsString();
        int programados = JsonPath.<java.util.List<Integer>>read(cuerpo, "$[?(@.trabajadorId == " + rosa + ")].minutosProgramados").get(0);
        int trabajados = JsonPath.<java.util.List<Integer>>read(cuerpo, "$[?(@.trabajadorId == " + rosa + ")].minutosTrabajados").get(0);
        int falta = JsonPath.<java.util.List<Integer>>read(cuerpo, "$[?(@.trabajadorId == " + rosa + ")].minutosFalta").get(0);
        org.assertj.core.api.Assertions.assertThat(falta).isZero();
        org.assertj.core.api.Assertions.assertThat(Math.abs(programados - trabajados)).isLessThanOrEqualTo(1);
    }

    // ---------- 2. calificación ----------

    @Test
    void calificaDestacadoConObservacionesYEnRiesgo() throws Exception {
        int ana = jdbc.queryForObject("INSERT INTO trabajador (dni, nombres, apellidos) VALUES ('97770003', 'Ana', 'Torres') "
                + "RETURNING id", Integer.class);
        jdbc.update("INSERT INTO usuario (username, password_hash, rol_id, trabajador_id) VALUES ('v.ana', 'x', "
                + "(SELECT id FROM rol WHERE codigo = 'OPERADOR'), ?)", ana);
        for (int t : new int[] {rosa, luis, ana}) {
            programar(t, octubre(5), 1);
            programar(t, octubre(6), 1);
        }
        for (int dia = 5; dia <= 6; dia++) {
            jornada(rosa, octubre(dia), hora(dia, 6, 0), hora(dia, 14, 0), true, "TRABAJADOR", 480, 0, 0, 0);
            jornada(luis, octubre(dia), hora(dia, 6, 20), hora(dia, 14, 20), true, "TRABAJADOR", 480, 20, 20, 20);
        }

        resumen("2026-10-05", "2026-10-06")
                .andExpect(campo(rosa, "calificacion").value(Matchers.contains("DESTACADO")))
                .andExpect(campo(luis, "calificacion").value(Matchers.contains("CON_OBSERVACIONES")))
                .andExpect(campo(ana, "calificacion").value(Matchers.contains("EN_RIESGO")))
                .andExpect(campo(ana, "diasFaltados").value(Matchers.contains(2)));
    }

    // ---------- 3. anomalías ----------

    @Test
    void detectaSinCierreMasDe16HorasPocoDescansoYNoProgramadas() throws Exception {
        programar(rosa, octubre(7), 1);
        jornada(rosa, octubre(7), hora(7, 6, 0), hora(7, 23, 0), true, "TRABAJADOR", 1020, 540, 0, 0);
        jornada(rosa, octubre(8), hora(8, 5, 0), hora(8, 13, 0), false, "SIN_CIERRE", 480, 480, 0, 0);

        anomalias("2026-10-07", "2026-10-08").andExpect(status().isOk())
                .andExpect(tipos(rosa, "2026-10-07").value(Matchers.containsInAnyOrder("JORNADA_LARGA")))
                .andExpect(tipos(rosa, "2026-10-08")
                        .value(Matchers.containsInAnyOrder("DESCANSO_CORTO", "NO_PROGRAMADA", "SIN_CIERRE")));
    }

    @Test
    void elDescansoCortoSeComparaConLaJornadaAnteriorAlPeriodo() throws Exception {
        jornada(rosa, octubre(15), hora(15, 15, 0), hora(15, 23, 0), false, "TRABAJADOR", 480, 480, 0, 0);
        jornada(rosa, octubre(16), hora(16, 5, 0), hora(16, 13, 0), false, "TRABAJADOR", 480, 480, 0, 0);

        anomalias("2026-10-16", "2026-10-31")
                .andExpect(tipos(rosa, "2026-10-16").value(Matchers.hasItem("DESCANSO_CORTO")))
                .andExpect(tipos(rosa, "2026-10-15").value(Matchers.empty()));
    }

    @Test
    void registraLosIngresosRechazadosPorSesionDoble() throws Exception {
        jdbc.update("INSERT INTO ingreso_rechazado (usuario_id, terminal_id, fecha_hora, motivo) VALUES (?, ?, ?, ?)",
                e.operador, e.terminal, hora(9, 10, 30), "Tu cuenta ya tiene una sesión abierta en la terminal V-T1.");

        anomalias("2026-10-09", "2026-10-09")
                .andExpect(tipos(rosa, "2026-10-09").value(Matchers.contains("SESION_DOBLE")))
                .andExpect(jsonPath("$[?(@.trabajadorId == " + rosa + ")].detalle")
                        .value(Matchers.contains(Matchers.containsString("V-T1"))));
    }

    // ---------- 4. permisos ----------

    @Test
    void elDuenoNoVeResumenNiAnomalias() throws Exception {
        String dueno = Escenario.entrar(mvc, "v.dueno");
        for (String ruta : new String[] {"/api/v1/personal/resumen", "/api/v1/personal/anomalias",
                "/api/v1/personal/" + rosa + "/jornadas"}) {
            mvc.perform(get(ruta).header("Authorization", "Bearer " + dueno)).andExpect(status().isForbidden());
        }
    }

    // ---------- utilidades ----------

    private ResultActions resumen(String desde, String hasta) throws Exception {
        return mvc.perform(get("/api/v1/personal/resumen").param("desde", desde).param("hasta", hasta)
                .header("Authorization", "Bearer " + admin));
    }

    private ResultActions anomalias(String desde, String hasta) throws Exception {
        return mvc.perform(get("/api/v1/personal/anomalias").param("desde", desde).param("hasta", hasta)
                .header("Authorization", "Bearer " + admin));
    }

    private static org.springframework.test.web.servlet.result.JsonPathResultMatchers campo(int trabajador, String campo) {
        return jsonPath("$[?(@.trabajadorId == " + trabajador + ")]." + campo);
    }

    private static org.springframework.test.web.servlet.result.JsonPathResultMatchers tipos(int trabajador, String fecha) {
        return jsonPath("$[?(@.trabajadorId == " + trabajador + " && @.fecha == '" + fecha + "')].tipo");
    }

    private static LocalDate octubre(int dia) {
        return LocalDate.of(2026, 10, dia);
    }

    private static OffsetDateTime hora(int dia, int h, int m) {
        return LocalDateTime.of(2026, 10, dia, h, m).atZone(Fechas.ZONA).toOffsetDateTime();
    }

    private void programar(int trabajador, LocalDate fecha, int turno) {
        jdbc.update("INSERT INTO programacion_turno (trabajador_id, fecha, turno_id, registrado_por) VALUES (?, ?, ?, ?)",
                trabajador, fecha, turno, e.admin);
    }

    private void jornada(int trabajador, LocalDate fecha, OffsetDateTime entrada, OffsetDateTime salida, boolean programada,
            String cierre, int trabajados, int extra, int falta, int tardanza) {
        OffsetDateTime inicio = programada ? fecha.atTime(6, 0).atZone(Fechas.ZONA).toOffsetDateTime() : null;
        jdbc.update("""
                INSERT INTO asistencia (trabajador_id, fecha, turno_id, hora_entrada, hora_salida, programada,
                    programado_inicio, programado_fin, estado, cierre, minutos_trabajados, minutos_extra,
                    minutos_falta, minutos_tardanza)
                VALUES (?, ?, 1, ?, ?, ?, ?, ?, 'CERRADA', ?, ?, ?, ?, ?)""", trabajador, fecha, entrada, salida, programada,
                inicio, inicio == null ? null : inicio.plusHours(8), cierre, trabajados, extra, falta, tardanza);
    }
}
