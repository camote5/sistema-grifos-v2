package pe.edu.tecsup.grifo.facturacion;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Desglose del IGV. Los precios del grifo incluyen IGV: gravada = total ÷ (1 + tasa) a 2 decimales
 * e IGV = total - gravada, así gravada + IGV siempre da exactamente el total cobrado.
 */
public final class Montos {

    private Montos() {
    }

    public record Desglose(BigDecimal gravada, BigDecimal igv, BigDecimal total) {

        public Desglose sumar(Desglose otro) {
            return new Desglose(gravada.add(otro.gravada), igv.add(otro.igv), total.add(otro.total));
        }
    }

    public static final Desglose CERO = new Desglose(BigDecimal.ZERO.setScale(2), BigDecimal.ZERO.setScale(2),
            BigDecimal.ZERO.setScale(2));

    public static Desglose desglosar(BigDecimal total, BigDecimal tasaIgv) {
        BigDecimal gravada = total.divide(BigDecimal.ONE.add(tasaIgv), 2, RoundingMode.HALF_UP);
        return new Desglose(gravada, total.subtract(gravada), total);
    }

    /** Valor unitario sin IGV, con más decimales porque SUNAT lo admite y evita descuadres. */
    public static BigDecimal sinIgv(BigDecimal precio, BigDecimal tasaIgv) {
        return precio.divide(BigDecimal.ONE.add(tasaIgv), 6, RoundingMode.HALF_UP);
    }
}
