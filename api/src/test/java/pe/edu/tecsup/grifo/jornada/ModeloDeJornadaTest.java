package pe.edu.tecsup.grifo.jornada;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.prueba.Escenario;
import pe.edu.tecsup.grifo.trabajador.TrabajadorRepository;
import pe.edu.tecsup.grifo.turno.TurnoRepository;

/**
 * Modelo de V16 (docs/v2/backend.md 4.14): la jornada guarda sus minutos y un trabajador tiene a lo
 * sumo una jornada abierta; la programación es una por trabajador y fecha.
 */
@SpringBootTest
@Transactional
class ModeloDeJornadaTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private JornadaRepository jornadas;
    @Autowired
    private ProgramacionTurnoRepository programaciones;
    @Autowired
    private TrabajadorRepository trabajadores;
    @Autowired
    private TurnoRepository turnos;

    private Escenario e;
    private int trabajador;

    @BeforeEach
    void preparar() {
        e = Escenario.preparar(jdbc, passwordEncoder);
        trabajador = jdbc.queryForObject("SELECT trabajador_id FROM usuario WHERE id = ?", Integer.class, e.operador);
    }

    @Test
    void seGuardaUnaJornadaConSusMinutosYUnaSolaAbiertaPorTrabajador() {
        LocalDate hoy = LocalDate.of(2026, 10, 30);
        OffsetDateTime inicio = hoy.atTime(6, 0).atZone(Fechas.ZONA).toOffsetDateTime();
        Jornada jornada = new Jornada(trabajadores.getReferenceById(trabajador), hoy, turnos.getReferenceById((short) 1),
                inicio, inicio.plusHours(8), inicio.plusMinutes(20));
        jornada.aplicar(new CalculoDeJornada.Minutos(460, 0, 20, 20));
        jornadas.saveAndFlush(jornada);

        Jornada leida = jornadas.findById(jornada.getId()).orElseThrow();
        assertThat(leida.getEstado()).isEqualTo(Jornada.ABIERTA);
        assertThat(leida.isProgramada()).isTrue();
        assertThat(leida.getMinutosTrabajados()).isEqualTo(460);
        assertThat(leida.getMinutosTardanza()).isEqualTo(20);

        Jornada otra = new Jornada(trabajadores.getReferenceById(trabajador), hoy, turnos.getReferenceById((short) 2),
                null, null, inicio.plusHours(9));
        assertThatThrownBy(() -> jornadas.saveAndFlush(otra)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void laProgramacionEsUnaPorTrabajadorYFecha() {
        LocalDate dia = LocalDate.of(2026, 11, 2);
        programaciones.saveAndFlush(new ProgramacionTurno(trabajadores.getReferenceById(trabajador), dia,
                turnos.getReferenceById((short) 1), e.admin));
        assertThat(programaciones.findByTrabajadorIdAndFecha(trabajador, dia)).isPresent();

        assertThatThrownBy(() -> programaciones.saveAndFlush(new ProgramacionTurno(
                trabajadores.getReferenceById(trabajador), dia, turnos.getReferenceById((short) 3), e.admin)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
