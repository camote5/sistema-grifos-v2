package pe.edu.tecsup.grifo.isla.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** Cuerpos de las peticiones de GRIFO-31. */
public final class Solicitudes {

    private Solicitudes() {
    }

    public record IslaRequest(
            @NotNull(message = "La estación es obligatoria")
            Short estacionId,

            @NotBlank(message = "El código es obligatorio")
            @Size(max = 10, message = "El código admite hasta 10 caracteres")
            @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "El código solo admite letras, números y guion")
            String codigo,

            @NotBlank(message = "El nombre es obligatorio")
            @Size(max = 50, message = "El nombre admite hasta 50 caracteres")
            String nombre) {
    }

    public record IslaActualizacion(
            @NotBlank(message = "El nombre es obligatorio")
            @Size(max = 50, message = "El nombre admite hasta 50 caracteres")
            String nombre,

            @NotNull(message = "Indica si la isla está activa")
            Boolean activo) {
    }

    public record SurtidorRequest(
            @NotBlank(message = "El código es obligatorio")
            @Size(max = 10, message = "El código admite hasta 10 caracteres")
            @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "El código solo admite letras, números y guion")
            String codigo) {
    }

    public record ActivoRequest(
            @NotNull(message = "Indica si está activo")
            Boolean activo) {
    }

    public record MangueraRequest(
            @NotNull(message = "El número de manguera es obligatorio")
            @Min(value = 1, message = "El número de manguera va de 1 a 8")
            @Max(value = 8, message = "El número de manguera va de 1 a 8")
            Short numero,

            @NotNull(message = "El tanque es obligatorio")
            Integer tanqueId) {
    }

    public record MangueraActualizacion(
            @NotNull(message = "El tanque es obligatorio")
            Integer tanqueId,

            @NotNull(message = "Indica si la manguera está activa")
            Boolean activo) {
    }
}
