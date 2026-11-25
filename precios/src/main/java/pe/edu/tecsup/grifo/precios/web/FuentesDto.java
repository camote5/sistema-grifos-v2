package pe.edu.tecsup.grifo.precios.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** Lo último que leyó ms-precios y qué tan viejo es. */
public record FuentesDto(ListaDto ultimaLista, List<SenalDto> senales) {

    public record ListaDto(String numero, String url, OffsetDateTime vigenteDesde, String estado,
            OffsetDateTime leidaEn, int valores) {
    }

    public record SenalDto(String tipo, BigDecimal valor, String fuente, OffsetDateTime fechaDato,
            OffsetDateTime leidaEn, long antiguedadMinutos) {
    }
}
