package pe.edu.tecsup.grifo.recepcion.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.recepcion.RecepcionCisterna;

/** Petición y respuesta de GRIFO-25. */
public final class RecepcionDtos {

    private RecepcionDtos() {
    }

    /** fechaHora es opcional: sin ella, la recepción se registra con la hora actual. */
    public record RecepcionRequest(
            @NotNull(message = "El tanque es obligatorio")
            Integer tanqueId,

            @NotBlank(message = "La guía de remisión es obligatoria")
            @Size(max = 30, message = "La guía de remisión admite hasta 30 caracteres")
            @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "La guía solo admite letras, números y guion")
            String guiaRemision,

            @NotNull(message = "El volumen es obligatorio")
            @DecimalMin(value = "0.001", message = "El volumen debe ser mayor que cero")
            @Digits(integer = 9, fraction = 3, message = "El volumen admite hasta 9 enteros y 3 decimales")
            BigDecimal volumenGal,

            OffsetDateTime fechaHora) {
    }

    public record RecepcionResponse(Integer id, Integer tanqueId, String tanque, String producto,
            String guiaRemision, BigDecimal volumenGal, OffsetDateTime fechaHora, Integer registradoPor) {

        public static RecepcionResponse de(RecepcionCisterna r) {
            var tanque = r.getTanque();
            return new RecepcionResponse(r.getId(), tanque.getId(), tanque.getCodigo(),
                    tanque.getProducto().getNombre(), r.getGuiaRemision(), r.getVolumenGal(),
                    Fechas.enPeru(r.getFechaHora()), r.getRegistradoPor());
        }
    }
}
