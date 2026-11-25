package pe.edu.tecsup.grifo.precios.comun;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/** Fechas de ms-precios, siempre en hora de Lima. */
public final class Fechas {

    public static final ZoneId ZONA = ZoneId.of("America/Lima");

    private Fechas() {
    }

    /** Momento actual en hora de Lima, truncado a microsegundos como lo guarda PostgreSQL. */
    public static OffsetDateTime ahora() {
        return OffsetDateTime.now(ZONA).truncatedTo(ChronoUnit.MICROS);
    }

    /** Convierte a hora de Lima, para responder. Acepta null. */
    public static OffsetDateTime enLima(OffsetDateTime fecha) {
        return fecha == null ? null : fecha.atZoneSameInstant(ZONA).toOffsetDateTime();
    }

    /** Las 00:00 de Lima de ese día: la hora desde la que rige una lista. */
    public static OffsetDateTime inicioDelDia(LocalDate dia) {
        return dia.atStartOfDay(ZONA).toOffsetDateTime();
    }
}
