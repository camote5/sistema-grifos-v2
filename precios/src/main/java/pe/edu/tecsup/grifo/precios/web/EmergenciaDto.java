package pe.edu.tecsup.grifo.precios.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** El precio de emergencia publicado, el que había antes y, si se aleja del tope configurado, una advertencia. */
public record EmergenciaDto(String sede, String producto, BigDecimal precio, long version, OffsetDateTime vigenteDesde,
        String origen, BigDecimal precioAnterior, String advertencia) {
}
