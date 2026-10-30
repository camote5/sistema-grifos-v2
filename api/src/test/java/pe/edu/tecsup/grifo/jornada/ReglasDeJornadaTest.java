package pe.edu.tecsup.grifo.jornada;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.terminal.SesionTerminalRepository;
import pe.edu.tecsup.grifo.terminal.TerminalRepository;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Reglas de la jornada en fechas fijas (docs/v2/backend.md 4.14), llamando al servicio con la hora
 * de cada sesión. Criterios:
 * 1. Si caben dos turnos programados, la jornada toma el de inicio más cercano a la entrada.
 * 2. Una jornada no programada no se cierra sola antes de 2 h después del fin del turno de su hora.
 * 3. Un ingreso que nunca se aprobó no suma minutos.
 */
@SpringBootTest
@Transactional
class ReglasDeJornadaTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JornadaService servicio;
    @Autowired
    private JornadaRepository jornadas;
    @Autowired
    private SesionTerminalRepository sesiones;
    @Autowired
    private UsuarioRepository usuarios;
    @Autowired
    private TerminalRepository terminales;
    @PersistenceContext
    private EntityManager em;

    private Escenario e;
    private int trabajador;

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder);
        trabajador = jdbc.queryForObject("SELECT trabajador_id FROM usuario WHERE id = ?", Integer.class, e.operador);
    }

    @Test
    void conDosTurnosPosiblesGanaElDeInicioMasCercano() {
        programar(LocalDate.of(2026, 10, 20), 3); // Noche del 20, no trabajada
        programar(LocalDate.of(2026, 10, 21), 1); // Mañana del 21
        SesionTerminal sesion = entrar(hora(21, 4, 30), SesionTerminal.APROBADA);

        Jornada jornada = jornadas.findById(sesion.getJornadaId()).orElseThrow();
        assertThat(jornada.getFecha()).isEqualTo(LocalDate.of(2026, 10, 21));
        assertThat(jornada.getProgramadoInicio()).isEqualTo(hora(21, 6, 0));
    }

    @Test
    void unaJornadaNoProgramadaNoSeCierraAntesDelFinDeSuTurno() {
        SesionTerminal sesion = entrar(hora(21, 14, 30), SesionTerminal.APROBADA);
        sesion.cerrar(hora(21, 15, 0), SesionTerminal.SALIDA); // una pausa larga: vuelve más tarde
        em.flush();

        servicio.cerrarOlvidadas(hora(21, 18, 0));
        assertThat(estado(sesion)).isEqualTo(Jornada.ABIERTA);
        servicio.cerrarOlvidadas(hora(22, 0, 30)); // Tarde termina a las 22:00; 2 h después se cierra
        assertThat(estado(sesion)).isEqualTo(Jornada.CERRADA);
    }

    @Test
    void unIngresoQueNuncaSeAproboNoSumaMinutos() {
        programar(LocalDate.of(2026, 10, 21), 1);
        SesionTerminal sesion = entrar(hora(21, 6, 0), SesionTerminal.PENDIENTE);
        sesion.cerrar(hora(21, 14, 0), SesionTerminal.VENCIDA);
        em.flush();

        servicio.cerrarOlvidadas(hora(21, 17, 0));
        Jornada jornada = jornadas.findById(sesion.getJornadaId()).orElseThrow();
        assertThat(jornada.getEstado()).isEqualTo(Jornada.CERRADA);
        assertThat(jornada.getMinutosTrabajados()).isZero();
        assertThat(jornada.getMinutosFalta()).isEqualTo(480);
    }

    // ---------- utilidades ----------

    private SesionTerminal entrar(OffsetDateTime inicio, String estado) {
        SesionTerminal sesion = sesiones.save(new SesionTerminal(usuarios.findById(e.operador).orElseThrow(),
                terminales.findById(e.terminal).orElseThrow(), inicio, estado));
        servicio.alAbrirSesion(sesion);
        em.flush();
        return sesion;
    }

    private String estado(SesionTerminal sesion) {
        em.flush();
        return jdbc.queryForObject("SELECT estado FROM asistencia WHERE id = ?", String.class, sesion.getJornadaId());
    }

    private void programar(LocalDate fecha, int turno) {
        jdbc.update("INSERT INTO programacion_turno (trabajador_id, fecha, turno_id, registrado_por) VALUES (?, ?, ?, ?)",
                trabajador, fecha, turno, e.admin);
    }

    private static OffsetDateTime hora(int dia, int h, int m) {
        return LocalDateTime.of(2026, 10, dia, h, m).atZone(Fechas.ZONA).toOffsetDateTime();
    }
}
