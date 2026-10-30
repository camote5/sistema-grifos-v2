package pe.edu.tecsup.grifo.tanque.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.tanque.Tanque;

/** Peticiones y respuesta de GRIFO-23. Volúmenes en galones con hasta 3 decimales. */
public final class TanqueDtos {

    private TanqueDtos() {
    }

    public record TanqueRequest(
            @NotNull(message = "La estación es obligatoria")
            Short estacionId,

            @NotBlank(message = "El código es obligatorio")
            @Size(max = 20, message = "El código admite hasta 20 caracteres")
            @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "El código solo admite letras, números y guion")
            String codigo,

            @NotNull(message = "El producto es obligatorio")
            Integer productoId,

            @NotNull(message = "La capacidad es obligatoria")
            @DecimalMin(value = "0.001", message = "La capacidad debe ser mayor que cero")
            @Digits(integer = 9, fraction = 3, message = "La capacidad admite hasta 9 enteros y 3 decimales")
            BigDecimal capacidadGal,

            @NotNull(message = "El nivel mínimo es obligatorio")
            @DecimalMin(value = "0", message = "El nivel mínimo no puede ser negativo")
            @Digits(integer = 9, fraction = 3, message = "El nivel admite hasta 9 enteros y 3 decimales")
            BigDecimal nivelMinimoGal,

            @NotNull(message = "El nivel crítico es obligatorio")
            @DecimalMin(value = "0", message = "El nivel crítico no puede ser negativo")
            @Digits(integer = 9, fraction = 3, message = "El nivel admite hasta 9 enteros y 3 decimales")
            BigDecimal nivelCriticoGal,

            @NotNull(message = "Indica cuántos ramales tiene el tanque")
            @Min(value = 1, message = "El tanque tiene de 1 a 12 ramales")
            @Max(value = 12, message = "El tanque tiene de 1 a 12 ramales")
            Short ramales) {
    }

    /**
     * Niveles y estado se editan siempre. codigo, productoId y capacidadGal son opcionales y solo
     * se envían para corregir un tanque recién registrado (docs/v2/backend.md, 4.11).
     */
    public record TanqueActualizacion(
            @Size(max = 20, message = "El código admite hasta 20 caracteres")
            @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "El código solo admite letras, números y guion")
            String codigo,

            Integer productoId,

            @DecimalMin(value = "0.001", message = "La capacidad debe ser mayor que cero")
            @Digits(integer = 9, fraction = 3, message = "La capacidad admite hasta 9 enteros y 3 decimales")
            BigDecimal capacidadGal,

            @NotNull(message = "El nivel mínimo es obligatorio")
            @DecimalMin(value = "0", message = "El nivel mínimo no puede ser negativo")
            @Digits(integer = 9, fraction = 3, message = "El nivel admite hasta 9 enteros y 3 decimales")
            BigDecimal nivelMinimoGal,

            @NotNull(message = "El nivel crítico es obligatorio")
            @DecimalMin(value = "0", message = "El nivel crítico no puede ser negativo")
            @Digits(integer = 9, fraction = 3, message = "El nivel admite hasta 9 enteros y 3 decimales")
            BigDecimal nivelCriticoGal,

            @NotNull(message = "Indica si el tanque está activo")
            Boolean activo,

            /** Opcional: cantidad de ramales activos; solo sube (para bajar se retira uno libre). */
            @Min(value = 1, message = "El tanque tiene de 1 a 12 ramales")
            @Max(value = 12, message = "El tanque tiene de 1 a 12 ramales")
            Short ramales) {
    }

    public record TanqueResponse(Integer id, Short estacionId, String estacionCodigo, String codigo, Integer productoId, String productoCodigo,
            String productoNombre, BigDecimal capacidadGal, BigDecimal nivelMinimoGal, BigDecimal nivelCriticoGal,
            boolean activo, OffsetDateTime creadoEn, String unidad, List<RamalResponse> ramales) {

        public static TanqueResponse de(Tanque t, List<RamalResponse> ramales) {
            var p = t.getProducto();
            return new TanqueResponse(t.getId(), t.getEstacion().getId(), t.getEstacion().getCodigo(), t.getCodigo(), p.getId(), p.getCodigo(), p.getNombre(),
                    t.getCapacidadGal(), t.getNivelMinimoGal(), t.getNivelCriticoGal(), t.estaActivo(),
                    Fechas.enPeru(t.getCreadoEn()), p.getUnidad(), ramales);
        }
    }
}
