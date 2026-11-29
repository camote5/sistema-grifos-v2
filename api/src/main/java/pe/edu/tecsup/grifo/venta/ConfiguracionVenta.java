package pe.edu.tecsup.grifo.venta;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parámetros de la venta (grifo.venta.*).
 *
 * @param parecidaSegundos una venta igual a otra de su misma caja hecha hace este tiempo o menos pide confirmar;
 *        0 lo desactiva
 */
@ConfigurationProperties(prefix = "grifo.venta")
public record ConfiguracionVenta(int parecidaSegundos) {

    public ConfiguracionVenta {
        parecidaSegundos = Math.max(parecidaSegundos, 0);
    }
}
