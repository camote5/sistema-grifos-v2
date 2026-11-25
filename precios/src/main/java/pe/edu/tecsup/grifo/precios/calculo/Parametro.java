package pe.edu.tecsup.grifo.precios.calculo;

import java.math.BigDecimal;

/**
 * Parámetros de una sede y un combustible. Flete, margen y límites en S/ por galón con IGV incluido;
 * {@code maxSaltoLista} en porcentaje (12 = 12 %).
 */
public record Parametro(BigDecimal flete, BigDecimal margen, BigDecimal margenMinimo, BigDecimal redondeo,
        BigDecimal maxCambio, BigDecimal maxCambioDia, BigDecimal maxSaltoLista) {

    public Parametro conRedondeo(BigDecimal nuevo) {
        return new Parametro(flete, margen, margenMinimo, nuevo, maxCambio, maxCambioDia, maxSaltoLista);
    }

    public Parametro conRedondeo(String nuevo) {
        return conRedondeo(new BigDecimal(nuevo));
    }
}
