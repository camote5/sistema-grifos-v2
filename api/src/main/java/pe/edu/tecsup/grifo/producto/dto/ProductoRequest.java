package pe.edu.tecsup.grifo.producto.dto;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * Datos para crear un producto. El precio inicial es opcional. Un combustible se habilita desde el catálogo
 * oficial: solo necesita {@code combustible} (la clave); código, nombre, unidad y letra de ramal salen del catálogo
 * y se ignoran si llegan. Un producto de tienda sigue llevando sus datos libres.
 */
public record ProductoRequest(
        @Size(max = 20, message = "El código admite hasta 20 caracteres")
        @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "El código solo admite letras, números y guion")
        String codigo,

        @Size(max = 80, message = "El nombre admite hasta 80 caracteres")
        String nombre,

        @NotBlank(message = "El tipo es obligatorio")
        @Pattern(regexp = "COMBUSTIBLE|TIENDA", message = "El tipo debe ser COMBUSTIBLE o TIENDA")
        String tipo,

        @Pattern(regexp = "GAL|L|M3|UND", message = "La unidad debe ser GAL, L, M3 o UND")
        String unidad,

        @DecimalMin(value = "0.01", message = "El precio debe ser mayor que cero")
        @Digits(integer = 8, fraction = 2, message = "El precio admite hasta 8 enteros y 2 decimales")
        BigDecimal precio,

        /** Se ignora en un combustible: la letra de ramal sale del catálogo. */
        @Pattern(regexp = "[A-Z]", message = "La letra de ramal es una sola letra mayúscula")
        String letraRamal,

        /** Clave del catálogo (por ejemplo GASOHOL_REGULAR); solo para un combustible. */
        @Size(max = 30, message = "La clave del combustible admite hasta 30 caracteres")
        String combustible) {

    private boolean esCombustible() {
        return "COMBUSTIBLE".equals(tipo);
    }

    @AssertTrue(message = "El código es obligatorio")
    public boolean isCodigoDeTienda() {
        return esCombustible() || (codigo != null && !codigo.isBlank());
    }

    @AssertTrue(message = "El nombre es obligatorio")
    public boolean isNombreDeTienda() {
        return esCombustible() || (nombre != null && !nombre.isBlank());
    }

    @AssertTrue(message = "La unidad es obligatoria")
    public boolean isUnidadDeTienda() {
        return esCombustible() || (unidad != null && !unidad.isBlank());
    }

    @AssertTrue(message = "Un producto de tienda no lleva combustible del catálogo")
    public boolean isTiendaSinCombustible() {
        return esCombustible() || combustible == null || combustible.isBlank();
    }
}
