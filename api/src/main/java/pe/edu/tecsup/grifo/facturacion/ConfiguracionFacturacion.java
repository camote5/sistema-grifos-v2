package pe.edu.tecsup.grifo.facturacion;

import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Parámetros de facturación (grifo.facturacion.*). Los montos legales deben confirmarse con el
 * contador: por eso son configurables y no están fijos en el código.
 *
 * @param tasaIgv tasa del IGV (0.18)
 * @param montoBoletaIdentificada desde este total la boleta debe identificar al cliente
 * @param envioInmediato intentar el envío al PSE apenas se guarda la venta
 * @param loteCola cuántos comprobantes toma la cola en cada vuelta
 */
@ConfigurationProperties(prefix = "grifo.facturacion")
public record ConfiguracionFacturacion(BigDecimal tasaIgv, BigDecimal montoBoletaIdentificada,
        boolean envioInmediato, int loteCola) {

    public ConfiguracionFacturacion {
        tasaIgv = tasaIgv != null ? tasaIgv : new BigDecimal("0.18");
        montoBoletaIdentificada = montoBoletaIdentificada != null ? montoBoletaIdentificada : new BigDecimal("700.00");
        loteCola = loteCola > 0 ? loteCola : 20;
    }
}
