package pe.edu.tecsup.grifo.jornada;

import java.time.LocalDate;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;

/** Un rango de fechas de consulta; sin fechas es la quincena actual (1–15 o 16–fin de mes). */
record Periodo(LocalDate desde, LocalDate hasta) {

    static final int MAXIMO_DE_DIAS = 93;

    static Periodo de(LocalDate desde, LocalDate hasta) {
        if (desde == null && hasta == null) {
            return quincenaDe(LocalDate.now(Fechas.ZONA));
        }
        LocalDate inicio = desde != null ? desde : hasta;
        LocalDate fin = hasta != null ? hasta : desde;
        if (fin.isBefore(inicio)) {
            throw new ReglaDeNegocioException("La fecha final no puede ser anterior a la inicial");
        }
        if (inicio.plusDays(MAXIMO_DE_DIAS).isBefore(fin)) {
            throw new ReglaDeNegocioException("El período admite hasta " + MAXIMO_DE_DIAS + " días");
        }
        return new Periodo(inicio, fin);
    }

    static Periodo quincenaDe(LocalDate dia) {
        return dia.getDayOfMonth() <= 15
                ? new Periodo(dia.withDayOfMonth(1), dia.withDayOfMonth(15))
                : new Periodo(dia.withDayOfMonth(16), dia.withDayOfMonth(dia.lengthOfMonth()));
    }
}
