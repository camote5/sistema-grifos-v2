package pe.edu.tecsup.grifo.reporte;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;

/** Claves de periodo: semana ISO (lunes a domingo) y mes calendario, con sus bordes. */
class PeriodoTest {

    @ParameterizedTest(name = "{0} → {1} a {2}")
    @CsvSource({
            "2026-W43, 2026-10-19, 2026-10-25",
            "2026-w43, 2026-10-19, 2026-10-25",
            "2026-W01, 2025-12-29, 2026-01-04",  // la semana 1 empieza en el año anterior
            "2026-W53, 2026-12-28, 2027-01-03",  // 2026 tiene 53 semanas ISO
    })
    void laSemanaVaDeLunesADomingo(String semana, LocalDate desde, LocalDate hasta) {
        Periodo periodo = Periodo.semanal(semana);
        assertThat(periodo.primerDia()).isEqualTo(desde);
        assertThat(periodo.ultimoDia()).isEqualTo(hasta);
        assertThat(periodo.clave()).isEqualTo(semana.toUpperCase());
    }

    @ParameterizedTest(name = "{0} → {1} días")
    @CsvSource({"2026-10, 31", "2026-02, 28", "2028-02, 29", "2026-11, 30"})
    void elMesTieneSusDias(String mes, int dias) {
        Periodo periodo = Periodo.mensual(mes);
        assertThat(periodo.primerDia().getDayOfMonth()).isEqualTo(1);
        assertThat(periodo.ultimoDia().getDayOfMonth()).isEqualTo(dias);
        assertThat(periodo.hasta()).isEqualTo(periodo.ultimoDia().plusDays(1).atStartOfDay(java.time.ZoneId.of(
                "America/Lima")).toOffsetDateTime());
    }

    @ParameterizedTest(name = "antes de {0} {1} → {2}")
    @CsvSource({
            "DIARIO,  2026-03-01, 2026-02-28",
            "SEMANAL, 2026-W01,   2025-W52",
            "MENSUAL, 2026-01,    2025-12",
    })
    void elPeriodoAnteriorEsDelMismoTipo(String tipo, String clave, String anterior) {
        assertThat(Periodo.de(tipo, clave).anterior().clave()).isEqualTo(anterior);
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-43", "43", "2026-W54", "semana"})
    void unaSemanaMalEscritaSeRechaza(String semana) {
        assertThatThrownBy(() -> Periodo.semanal(semana)).isInstanceOf(ReglaDeNegocioException.class)
                .hasMessage("La semana debe tener el formato 2026-W43");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-13", "10-2026", "octubre"})
    void unMesMalEscritoSeRechaza(String mes) {
        assertThatThrownBy(() -> Periodo.mensual(mes)).isInstanceOf(ReglaDeNegocioException.class);
    }
}
