package pe.edu.tecsup.grifo.producto.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Datos editables de un producto. El estado se cambia siempre; nombre, código y unidad solo al
 * corregir un producto recién registrado y sin movimientos (docs/v2/backend.md, 4.11), porque las
 * ventas dependen de ellos. codigo y unidad son opcionales. El tipo no cambia. El precio tiene su
 * propio endpoint para conservar el historial. combustible es la clave del catálogo: enlaza un combustible que
 * todavía no la tiene; uno ya enlazado no cambia de nombre, código ni unidad.
 */
public record ProductoActualizacion(
        @Size(max = 20, message = "El código admite hasta 20 caracteres")
        String codigo,

        @Pattern(regexp = "GAL|L|M3|UND", message = "La unidad debe ser GAL, L, M3 o UND")
        String unidad,

        @NotBlank(message = "El nombre es obligatorio")
        @Size(max = 80, message = "El nombre admite hasta 80 caracteres")
        String nombre,

        @NotNull(message = "Indica si el producto está activo")
        Boolean activo,

        @Size(max = 30, message = "La clave del combustible admite hasta 30 caracteres")
        String combustible) {
}
