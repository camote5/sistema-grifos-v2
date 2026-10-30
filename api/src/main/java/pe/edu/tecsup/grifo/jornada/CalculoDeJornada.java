package pe.edu.tecsup.grifo.jornada;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;

/**
 * Reglas de minutos de una jornada (docs/v2/backend.md 4.14). Sin Spring: entradas y salida.
 * Trabajado: suma de las sesiones. Extra: lo trabajado fuera del turno programado. Falta: lo del
 * turno que no se trabajó, salvo los minutos dentro de la tolerancia. Tardanza: pasada la tolerancia,
 * todos los minutos desde el inicio del turno. Todo en minutos exactos, truncados.
 */
public final class CalculoDeJornada {

    public static final Duration TOLERANCIA = Duration.ofMinutes(15);

    /** Una sesión: desde su inicio hasta su fin (o hasta ahora si sigue abierta). */
    public record Tramo(OffsetDateTime inicio, OffsetDateTime fin) {
    }

    /** Minutos exactos de una jornada. */
    public record Minutos(int trabajados, int extra, int falta, int tardanza) {
    }

    private CalculoDeJornada() {
    }

    /** programadoInicio en null: jornada no programada, todo lo trabajado es extra. */
    public static Minutos calcular(OffsetDateTime programadoInicio, OffsetDateTime programadoFin, List<Tramo> sesiones) {
        return calcular(programadoInicio, programadoFin, sesiones, null);
    }

    /**
     * corte: para una jornada en curso, la hora actual. La falta solo cuenta el turno hasta el corte
     * (lo que aún no llega no se faltó); lo extra y la tardanza no cambian. Sin corte, el turno entero.
     */
    public static Minutos calcular(OffsetDateTime programadoInicio, OffsetDateTime programadoFin, List<Tramo> sesiones,
            OffsetDateTime corte) {
        long trabajado = 0;
        long dentro = 0;
        for (Tramo t : sesiones) {
            trabajado += segundos(t.inicio(), t.fin());
            if (programadoInicio != null) {
                dentro += segundos(max(t.inicio(), programadoInicio), min(t.fin(), programadoFin));
            }
        }
        int trabajados = minutos(trabajado);
        if (programadoInicio == null) {
            return new Minutos(trabajados, trabajados, 0, 0);
        }
        long tardanza = 0;
        long perdonado = 0;
        OffsetDateTime primera = sesiones.stream().map(Tramo::inicio).min(Comparator.naturalOrder()).orElse(null);
        if (primera != null && primera.isAfter(programadoInicio)) {
            long retraso = segundos(programadoInicio, primera);
            if (retraso > TOLERANCIA.toSeconds()) {
                tardanza = retraso;
            } else {
                perdonado = retraso;
            }
        }
        // La falta sale en minutos enteros para que lo trabajado dentro más la falta cuadre con lo programado.
        OffsetDateTime hasta = corte == null ? programadoFin : min(programadoFin, max(corte, programadoInicio));
        int falta = minutos(segundos(programadoInicio, hasta)) - minutos(dentro + perdonado);
        return new Minutos(trabajados, trabajados - minutos(dentro), Math.max(0, falta), minutos(tardanza));
    }

    private static long segundos(OffsetDateTime desde, OffsetDateTime hasta) {
        return Math.max(0, Duration.between(desde, hasta).toSeconds());
    }

    private static int minutos(long segundos) {
        return (int) (segundos / 60);
    }

    private static OffsetDateTime max(OffsetDateTime a, OffsetDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    private static OffsetDateTime min(OffsetDateTime a, OffsetDateTime b) {
        return a.isBefore(b) ? a : b;
    }
}
