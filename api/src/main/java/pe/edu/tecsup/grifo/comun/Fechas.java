package pe.edu.tecsup.grifo.comun;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/**
 * Fechas de la API, siempre en hora de Perú. PostgreSQL devuelve las fechas en UTC; sin esto,
 * un mismo instante saldría como 18:00Z en un endpoint y 13:00-05:00 en otro.
 */
public final class Fechas {

    public static final ZoneId ZONA = ZoneId.of("America/Lima");

    private Fechas() {
    }

    /** Momento actual en hora de Perú, truncado a microsegundos como lo guarda PostgreSQL. */
    public static OffsetDateTime ahora() {
        return OffsetDateTime.now(ZONA).truncatedTo(ChronoUnit.MICROS);
    }

    /** Convierte a hora de Perú, para responder. Acepta null. */
    public static OffsetDateTime enPeru(OffsetDateTime fecha) {
        return fecha == null ? null : fecha.atZoneSameInstant(ZONA).toOffsetDateTime();
    }
}
