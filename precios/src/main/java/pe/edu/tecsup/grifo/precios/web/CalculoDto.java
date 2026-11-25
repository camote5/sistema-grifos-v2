package pe.edu.tecsup.grifo.precios.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Un cálculo con su resultado (PENDIENTE, PUBLICADO, RETENIDO, FORZADO) y el motivo del revisor. */
public record CalculoDto(Long id, String sede, String producto, String lista, BigDecimal costo, BigDecimal precio,
        String resultado, String motivo, OffsetDateTime vigenteDesde, OffsetDateTime creadoEn) {
}
