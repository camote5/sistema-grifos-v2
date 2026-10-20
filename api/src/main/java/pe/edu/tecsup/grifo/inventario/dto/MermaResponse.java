package pe.edu.tecsup.grifo.inventario.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Merma de un tanque en el periodo que cierra su última medición (GRIFO-27).
 *
 * teoricoGal = inicialGal + entradasGal - salidasGal; mermaGal = teoricoGal - medidoGal.
 * Positiva: falta combustible. Negativa: sobra. Si no hay mediciones, calculada es false,
 * mensaje explica por qué y los montos van en null.
 */
public record MermaResponse(Integer tanqueId, String tanque, String producto, boolean calculada, String mensaje,
        OffsetDateTime desde, OffsetDateTime hasta, BigDecimal inicialGal, BigDecimal entradasGal,
        BigDecimal salidasGal, BigDecimal teoricoGal, BigDecimal medidoGal, BigDecimal mermaGal,
        BigDecimal porcentaje) {
}
