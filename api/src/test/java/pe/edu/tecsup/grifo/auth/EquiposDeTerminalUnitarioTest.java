package pe.edu.tecsup.grifo.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;
import pe.edu.tecsup.grifo.auth.dto.EquipoDeTerminal;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.terminal.Terminal;
import pe.edu.tecsup.grifo.turno.Turno;
import pe.edu.tecsup.grifo.turno.TurnoRepository;

/**
 * El turno del momento con un reloj fijo y repositorios simulados (sin levantar Spring): la Noche cruza la
 * medianoche, así que se prueba a las 23:30, a las 00:30 (ya del día siguiente) y en los bordes de los turnos.
 */
class EquiposDeTerminalUnitarioTest {

    private final AuthService autenticacion = mock(AuthService.class);
    private final TurnoRepository turnos = mock(TurnoRepository.class);

    private EquipoDeTerminal enHora(String instanteUtc) {
        Terminal terminal = new Terminal(new Estacion("E01", "Principal", null, null), null, "T-01", "Terminal 1");
        when(autenticacion.terminalActiva("cred")).thenReturn(terminal);
        when(turnos.findAll()).thenReturn(List.of(turno("Mañana", 6, 14), turno("Tarde", 14, 22), turno("Noche", 22, 6)));
        Clock reloj = Clock.fixed(Instant.parse(instanteUtc), Fechas.ZONA);
        return new EquiposDeTerminal(autenticacion, turnos, reloj).de("cred");
    }

    private static Turno turno(String nombre, int desde, int hasta) {
        Turno turno = BeanUtils.instantiateClass(Turno.class);
        ReflectionTestUtils.setField(turno, "nombre", nombre);
        ReflectionTestUtils.setField(turno, "horaInicio", LocalTime.of(desde, 0));
        ReflectionTestUtils.setField(turno, "horaFin", LocalTime.of(hasta, 0));
        return turno;
    }

    @Test
    void a23y30DeLimaEsNoche() {
        // 23:30 en Lima (UTC-5) = 04:30 UTC del día siguiente.
        EquipoDeTerminal equipo = enHora("2026-11-26T04:30:00Z");
        assertThat(equipo.turno().nombre()).isEqualTo("Noche");
        assertThat(equipo.turno().horaInicio()).isEqualTo(LocalTime.of(22, 0));
        assertThat(equipo.turno().horaFin()).isEqualTo(LocalTime.of(6, 0));
        assertThat(equipo.mangueras()).isEmpty();
        assertThat(equipo.islaCodigo()).isNull();
    }

    @Test
    void a0030DeLimaSigueSiendoNoche() {
        assertThat(enHora("2026-11-26T05:30:00Z").turno().nombre()).isEqualTo("Noche");
    }

    @Test
    void losBordesDeLosTurnos() {
        assertThat(enHora("2026-11-25T11:00:00Z").turno().nombre()).as("06:00 Lima").isEqualTo("Mañana");
        assertThat(enHora("2026-11-25T19:00:00Z").turno().nombre()).as("14:00 Lima").isEqualTo("Tarde");
        assertThat(enHora("2026-11-26T03:00:00Z").turno().nombre()).as("22:00 Lima").isEqualTo("Noche");
        assertThat(enHora("2026-11-25T10:59:00Z").turno().nombre()).as("05:59 Lima").isEqualTo("Noche");
    }

    @Test
    void sinTurnoQueContengaLaHoraEsNull() {
        Terminal terminal = new Terminal(new Estacion("E01", "Principal", null, null), null, "T-01", "Terminal 1");
        when(autenticacion.terminalActiva("cred")).thenReturn(terminal);
        when(turnos.findAll()).thenReturn(List.of(turno("Mañana", 6, 14)));
        Clock reloj = Clock.fixed(Instant.parse("2026-11-26T04:30:00Z"), Fechas.ZONA);
        assertThat(new EquiposDeTerminal(autenticacion, turnos, reloj).de("cred").turno()).isNull();
    }
}
