package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;

public record PrecioManual(
        @NotBlank(message = "es obligatoria") String sede,
        @NotBlank(message = "es obligatorio") String producto,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100")
        @Digits(integer = 3, fraction = 2, message = "admite hasta 2 decimales") BigDecimal precio) {
}
