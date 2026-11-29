package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Precio manual de emergencia de cualquier combustible: el motivo es obligatorio (10 a 200 caracteres). */
public record EmergenciaPeticion(
        @NotBlank(message = "es obligatoria") String sede,
        @NotBlank(message = "es obligatorio") String producto,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", inclusive = false, message = "debe ser mayor que cero")
        @DecimalMax(value = "100", message = "no puede pasar de 100")
        @Digits(integer = 3, fraction = 2, message = "admite hasta 2 decimales") BigDecimal precio,
        @NotBlank(message = "es obligatorio") @Size(min = 10, max = 200, message = "debe tener entre 10 y 200 caracteres")
        String motivo,
        /** El dueño vio el salto respecto del último precio y lo confirmó (si pasa del máximo configurado). */
        Boolean confirmado,
        /** El precio escrito por segunda vez (si el salto pasa del tope de doble escritura). */
        BigDecimal precioRepetido) {

    /** El motivo se recorta ANTES de validarse: diez espacios y una letra no son un motivo. */
    public EmergenciaPeticion {
        motivo = motivo == null ? null : motivo.trim();
    }
}
