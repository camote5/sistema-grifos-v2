package pe.edu.tecsup.grifo.turno;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalTime;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

/** A qué turno pertenece una hora; el turno noche cruza la medianoche. Valores límite. */
class TurnoTest {

    @ParameterizedTest(name = "{0} → mañana {1}, tarde {2}, noche {3}")
    @CsvSource({
            "05:59, false, false, true",
            "06:00, true,  false, false",
            "13:59, true,  false, false",
            "14:00, false, true,  false",
            "21:59, false, true,  false",
            "22:00, false, false, true",
            "00:00, false, false, true",
    })
    void cadaHoraCaeEnUnSoloTurno(String hora, boolean manana, boolean tarde, boolean noche) {
        LocalTime t = LocalTime.parse(hora);
        assertThat(turno("06:00", "14:00").incluye(t)).isEqualTo(manana);
        assertThat(turno("14:00", "22:00").incluye(t)).isEqualTo(tarde);
        assertThat(turno("22:00", "06:00").incluye(t)).isEqualTo(noche);
    }

    private static Turno turno(String inicio, String fin) {
        Turno turno = org.springframework.beans.BeanUtils.instantiateClass(Turno.class);
        ReflectionTestUtils.setField(turno, "horaInicio", LocalTime.parse(inicio));
        ReflectionTestUtils.setField(turno, "horaFin", LocalTime.parse(fin));
        return turno;
    }
}
