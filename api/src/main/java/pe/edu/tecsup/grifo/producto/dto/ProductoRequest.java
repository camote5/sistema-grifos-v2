package pe.edu.tecsup.grifo.producto.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/** Datos para crear un producto. El precio inicial es opcional. */
public record ProductoRequest(
        @NotBlank(message = "El código es obligatorio")
        @Size(max = 20, message = "El código admite hasta 20 caracteres")
        @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "El código solo admite letras, números y guion")
        String codigo,

        @NotBlank(message = "El nombre es obligatorio")
        @Size(max = 80, message = "El nombre admite hasta 80 caracteres")
        String nombre,

        @NotBlank(message = "El tipo es obligatorio")
        @Pattern(regexp = "COMBUSTIBLE|TIENDA", message = "El tipo debe ser COMBUSTIBLE o TIENDA")
        String tipo,

        @NotBlank(message = "La unidad es obligatoria")
        @Pattern(regexp = "GAL|L|M3|UND", message = "La unidad debe ser GAL, L, M3 o UND")
        String unidad,

        @DecimalMin(value = "0.01", message = "El precio debe ser mayor que cero")
        @Digits(integer = 8, fraction = 2, message = "El precio admite hasta 8 enteros y 2 decimales")
        BigDecimal precio,

        /** Letra de los códigos de ramal (P-R-1); obligatoria para un combustible (4.13). */
        @Pattern(regexp = "[A-Z]", message = "La letra de ramal es una sola letra mayúscula")
        String letraRamal) {

    @AssertTrue(message = "Un combustible necesita su letra de ramal")
    public boolean isLetraDeCombustible() {
        return !"COMBUSTIBLE".equals(tipo) || letraRamal != null;
    }
}
