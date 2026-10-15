package pe.edu.tecsup.grifo.producto.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Datos editables de un producto. El código, el tipo y la unidad no cambian: las ventas
 * ya registradas dependen de ellos. El precio tiene su propio endpoint para conservar el historial.
 */
public record ProductoActualizacion(
        @NotBlank(message = "El nombre es obligatorio")
        @Size(max = 80, message = "El nombre admite hasta 80 caracteres")
        String nombre,

        @NotNull(message = "Indica si el producto está activo")
        Boolean activo) {
}
