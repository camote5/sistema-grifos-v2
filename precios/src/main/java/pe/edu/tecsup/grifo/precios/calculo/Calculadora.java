package pe.edu.tecsup.grifo.precios.calculo;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Cálculo del precio: costo de la lista + flete + margen, redondeado hacia arriba. Clase pura. */
public final class Calculadora {

    private Calculadora() {
    }

    /** Pasa el valor de la lista a S/ por galón. {@code unidad}: GAL (sin cambio) o KG (× kg por galón). */
    public static BigDecimal aGalon(BigDecimal valor, String unidad, BigDecimal kgPorGalon) {
        return switch (unidad) {
            case "GAL" -> valor;
            case "KG" -> valor.multiply(kgPorGalon);
            default -> throw new IllegalArgumentException("Unidad desconocida: " + unidad);
        };
    }

    /** {@code costo + flete + margen}, subido al siguiente múltiplo de {@code redondeo}; escala 2. */
    public static BigDecimal precio(BigDecimal costoPorGalon, Parametro p) {
        BigDecimal bruto = costoPorGalon.add(p.flete()).add(p.margen());
        BigDecimal multiplos = bruto.divide(p.redondeo(), 0, RoundingMode.CEILING);
        return multiplos.multiply(p.redondeo()).setScale(2, RoundingMode.UNNECESSARY);
    }
}
