package pe.edu.tecsup.grifo.jornada;

/** Reglas de minutos de una jornada (docs/v2/backend.md 4.14). Sin Spring: entradas y salida. */
public final class CalculoDeJornada {

    /** Minutos exactos de una jornada. */
    public record Minutos(int trabajados, int extra, int falta, int tardanza) {
    }

    private CalculoDeJornada() {
    }
}
