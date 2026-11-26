package pe.edu.tecsup.grifo.precios.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Un precio publicado. {@code sede} y {@code producto} son los códigos de la API (E01, 002). */
public record PrecioVigente(String sede, String producto, BigDecimal precio, long version,
        OffsetDateTime vigenteDesde, String origen) {
}
