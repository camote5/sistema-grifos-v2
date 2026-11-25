package pe.edu.tecsup.grifo.producto.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * El precio que cobra una estación. {@code origen} es ESTACION si tiene precio propio (el que publica ms-precios) o
 * EMPRESA si no lo tiene y cobra el de toda la empresa.
 */
public record PrecioPorEstacionResponse(Short estacionId, String estacionCodigo, String estacionNombre,
        BigDecimal precio, OffsetDateTime vigenteDesde, String origen) {
}
