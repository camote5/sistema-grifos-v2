package pe.edu.tecsup.grifo.inventario.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.inventario.MedicionTanque;

/** Petición y respuesta de las mediciones físicas (GRIFO-27). */
public final class MedicionDtos {

    private MedicionDtos() {
    }

    /** fechaHora es opcional: sin ella, la medición se registra con la hora actual. */
    public record MedicionRequest(
            @NotNull(message = "El tanque es obligatorio")
            Integer tanqueId,

            @NotNull(message = "El volumen es obligatorio")
            @DecimalMin(value = "0", message = "El volumen no puede ser negativo")
            @Digits(integer = 9, fraction = 3, message = "El volumen admite hasta 9 enteros y 3 decimales")
            BigDecimal volumenGal,

            OffsetDateTime fechaHora) {
    }

    public record MedicionResponse(Long id, Integer tanqueId, String tanque, OffsetDateTime fechaHora,
            BigDecimal volumenGal, String origen, Integer registradoPor) {

        public static MedicionResponse de(MedicionTanque m) {
            return new MedicionResponse(m.getId(), m.getTanque().getId(), m.getTanque().getCodigo(),
                    Fechas.enPeru(m.getFechaHora()), m.getVolumenGal(), m.getOrigen(), m.getRegistradoPor());
        }
    }
}
