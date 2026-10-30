package pe.edu.tecsup.grifo.jornada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.jornada.CalculoDeJornada.Minutos;
import pe.edu.tecsup.grifo.jornada.CalculoDeJornada.Tramo;

/** Reglas de minutos de una jornada (docs/v2/backend.md 4.14): tolerancia de 15 min, minutos exactos. */
class CalculoDeJornadaTest {

    private static final LocalDate DIA = LocalDate.of(2026, 10, 30);

    @Test
    void turnoCompletoSinNovedad() {
        assertThat(manana(tramo(6, 0, 14, 0))).isEqualTo(new Minutos(480, 0, 0, 0));
    }

    @Test
    void dentroDeLaToleranciaNoHayTardanzaNiFalta() {
        assertThat(manana(tramo(6, 15, 14, 0))).isEqualTo(new Minutos(465, 0, 0, 0));
    }

    @Test
    void pasadaLaToleranciaLaTardanzaCuentaDesdeElInicio() {
        assertThat(manana(tramo(6, 20, 14, 0))).isEqualTo(new Minutos(460, 0, 20, 20));
    }

    @Test
    void salirAntesEsFalta() {
        assertThat(manana(tramo(6, 0, 13, 0))).isEqualTo(new Minutos(420, 0, 60, 0));
    }

    @Test
    void llegarAntesYQuedarseDespuesEsExtra() {
        assertThat(manana(tramo(5, 30, 14, 45))).isEqualTo(new Minutos(555, 75, 0, 0));
    }

    @Test
    void variasSesionesSeSumanSinContarHuecos() {
        assertThat(manana(tramo(6, 0, 10, 0), tramo(10, 30, 14, 0))).isEqualTo(new Minutos(450, 0, 30, 0));
    }

    @Test
    void losSegundosSeTruncanAlMinuto() {
        Tramo t = new Tramo(hora(DIA, 6, 0), hora(DIA, 13, 59).plusSeconds(59));
        assertThat(manana(t)).isEqualTo(new Minutos(479, 0, 1, 0));
    }

    @Test
    void nocheQueCruzaLaMedianoche() {
        LocalDate siguiente = DIA.plusDays(1);
        Minutos m = CalculoDeJornada.calcular(hora(DIA, 22, 0), hora(siguiente, 6, 0),
                List.of(new Tramo(hora(DIA, 21, 50), hora(siguiente, 6, 5))));
        assertThat(m).isEqualTo(new Minutos(495, 15, 0, 0));
    }

    @Test
    void enCursoLaFaltaSoloCuentaHastaAhora() {
        Minutos m = CalculoDeJornada.calcular(hora(DIA, 6, 0), hora(DIA, 14, 0), List.of(tramo(6, 0, 8, 0)),
                hora(DIA, 8, 0));
        assertThat(m).isEqualTo(new Minutos(120, 0, 0, 0));
        Minutos tarde = CalculoDeJornada.calcular(hora(DIA, 6, 0), hora(DIA, 14, 0), List.of(tramo(6, 30, 8, 0)),
                hora(DIA, 8, 0));
        assertThat(tarde).isEqualTo(new Minutos(90, 0, 30, 30));
    }

    @Test
    void noProgramadaTodoEsExtra() {
        Minutos m = CalculoDeJornada.calcular(null, null, List.of(tramo(15, 0, 19, 30)));
        assertThat(m).isEqualTo(new Minutos(270, 270, 0, 0));
    }

    private static Minutos manana(Tramo... tramos) {
        return CalculoDeJornada.calcular(hora(DIA, 6, 0), hora(DIA, 14, 0), List.of(tramos));
    }

    private static Tramo tramo(int h1, int m1, int h2, int m2) {
        return new Tramo(hora(DIA, h1, m1), hora(DIA, h2, m2));
    }

    private static OffsetDateTime hora(LocalDate dia, int h, int m) {
        return dia.atTime(h, m).atZone(Fechas.ZONA).toOffsetDateTime();
    }
}
