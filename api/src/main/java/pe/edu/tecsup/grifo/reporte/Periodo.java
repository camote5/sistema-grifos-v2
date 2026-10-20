package pe.edu.tecsup.grifo.reporte;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.IsoFields;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;

/**
 * Periodo de un reporte en hora de Perú: [desde, hasta). clave identifica el periodo como lo pide
 * la API: 2026-10-20 (día), 2026-W43 (semana ISO, de lunes a domingo) o 2026-10 (mes).
 */
public record Periodo(String tipo, String clave, LocalDate primerDia, LocalDate ultimoDia) {

    public static final String DIARIO = "DIARIO";
    public static final String SEMANAL = "SEMANAL";
    public static final String MENSUAL = "MENSUAL";

    public static Periodo diario(LocalDate fecha) {
        LocalDate dia = fecha != null ? fecha : LocalDate.now(Fechas.ZONA);
        return new Periodo(DIARIO, dia.toString(), dia, dia);
    }

    /** semana con el formato ISO 2026-W43; sin semana, la actual. */
    public static Periodo semanal(String semana) {
        LocalDate lunes;
        if (semana == null || semana.isBlank()) {
            lunes = LocalDate.now(Fechas.ZONA).with(java.time.DayOfWeek.MONDAY);
        } else {
            try {
                lunes = LocalDate.parse(semana.trim().toUpperCase() + "-1", DateTimeFormatter.ISO_WEEK_DATE);
            } catch (DateTimeParseException e) {
                throw new ReglaDeNegocioException("La semana debe tener el formato 2026-W43");
            }
        }
        String clave = lunes.get(IsoFields.WEEK_BASED_YEAR) + "-W"
                + String.format("%02d", lunes.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR));
        return new Periodo(SEMANAL, clave, lunes, lunes.plusDays(6));
    }

    /** mes con el formato 2026-10; sin mes, el actual. */
    public static Periodo mensual(String mes) {
        YearMonth ym;
        try {
            ym = mes == null || mes.isBlank() ? YearMonth.now(Fechas.ZONA) : YearMonth.parse(mes.trim());
        } catch (DateTimeParseException e) {
            throw new ReglaDeNegocioException("El mes debe tener el formato 2026-10");
        }
        return new Periodo(MENSUAL, ym.toString(), ym.atDay(1), ym.atEndOfMonth());
    }

    public static Periodo de(String tipo, String clave) {
        return switch (tipo) {
            case DIARIO -> {
                try {
                    yield diario(LocalDate.parse(clave));
                } catch (DateTimeParseException e) {
                    throw new ReglaDeNegocioException("El día debe tener el formato 2026-10-20");
                }
            }
            case SEMANAL -> semanal(clave);
            case MENSUAL -> mensual(clave);
            default -> throw new ReglaDeNegocioException("El periodo debe ser DIARIO, SEMANAL o MENSUAL");
        };
    }

    /** El periodo anterior del mismo tipo: el día, la semana o el mes previo. */
    public Periodo anterior() {
        return switch (tipo) {
            case DIARIO -> diario(primerDia.minusDays(1));
            case SEMANAL -> {
                LocalDate lunes = primerDia.minusWeeks(1);
                yield new Periodo(SEMANAL, lunes.get(IsoFields.WEEK_BASED_YEAR) + "-W"
                        + String.format("%02d", lunes.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)), lunes, lunes.plusDays(6));
            }
            default -> mensual(YearMonth.from(primerDia).minusMonths(1).toString());
        };
    }

    public OffsetDateTime desde() {
        return primerDia.atStartOfDay(Fechas.ZONA).toOffsetDateTime();
    }

    public OffsetDateTime hasta() {
        return ultimoDia.plusDays(1).atStartOfDay(Fechas.ZONA).toOffsetDateTime();
    }
}
