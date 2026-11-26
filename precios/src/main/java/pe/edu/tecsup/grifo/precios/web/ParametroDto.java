package pe.edu.tecsup.grifo.precios.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Parámetros de una sede y combustible. {@code calculo} solo viene al cambiarlos: el recálculo resultante. */
public record ParametroDto(String sede, String producto, BigDecimal flete, BigDecimal margen,
        BigDecimal margenMinimo, BigDecimal redondeo, BigDecimal maxCambio, BigDecimal maxCambioDia,
        BigDecimal maxSaltoLista, Integer actualizadoPor, OffsetDateTime actualizadoEn, CalculoDto calculo) {
}
