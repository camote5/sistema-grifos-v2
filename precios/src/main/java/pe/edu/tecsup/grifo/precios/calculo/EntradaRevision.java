package pe.edu.tecsup.grifo.precios.calculo;

import java.math.BigDecimal;

/**
 * Lo que el revisor necesita. {@code costo}, {@code vigente} y {@code costoAnterior} pueden ser null;
 * {@code cambiosHoy} es la suma de los valores absolutos de los cambios ya publicados en el día de Lima.
 */
public record EntradaRevision(BigDecimal costo, BigDecimal precio, BigDecimal vigente, BigDecimal cambiosHoy,
        BigDecimal costoAnterior, Parametro parametro) {
}
