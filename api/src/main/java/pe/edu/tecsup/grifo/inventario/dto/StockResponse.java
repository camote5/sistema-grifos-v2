package pe.edu.tecsup.grifo.inventario.dto;

import java.math.BigDecimal;

/**
 * Stock de un tanque en un instante (GRIFO-26). stockGal = recibidoGal - despachadoGal.
 * nivel: NORMAL, BAJO (en o bajo el mínimo) o CRITICO (en o bajo el crítico).
 */
public record StockResponse(Integer tanqueId, Short estacionId, String tanque, String producto, boolean activo,
        BigDecimal capacidadGal, BigDecimal recibidoGal, BigDecimal despachadoGal, BigDecimal stockGal,
        BigDecimal espacioLibreGal, BigDecimal porcentaje, String nivel, String unidad) {
}
