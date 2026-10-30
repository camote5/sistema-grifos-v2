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

    /** Agregar la isla siguiente de la estación: el número y el código los pone el sistema (V14). */
    public record IslaRequest(
            @NotNull(message = "La estación es obligatoria")
            Short estacionId) {
    }

    /** codigo es opcional: solo se envía para corregir una isla recién registrada (4.11). */
    public record IslaActualizacion(
            @Size(max = 10, message = "El código admite hasta 10 caracteres")
            @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "El código solo admite letras, números y guion")
            String codigo,

            @NotBlank(message = "El nombre es obligatorio")
            @Size(max = 50, message = "El nombre admite hasta 50 caracteres")
            String nombre,

            @NotNull(message = "Indica si la isla está activa")
            Boolean activo) {
    }

    /** El código del surtidor (S2-I6) lo pone el sistema; solo se activa o desactiva (4.13). */
    public record SurtidorActualizacion(
            @NotNull(message = "Indica si está activo")
            Boolean activo) {
    }

    public record ActivoRequest(
            @NotNull(message = "Indica si está activo")
            Boolean activo) {
    }

    /** La manguera toma el primer número libre del bloque de su surtidor y se conecta a un ramal libre (4.13). */
    public record MangueraRequest(
            @NotNull(message = "El ramal es obligatorio")
            Integer ramalId) {
    }

    /** Reasignar el ramal se permite siempre, aunque la manguera tenga ventas; el número no cambia (4.13). */
    public record MangueraActualizacion(
            @NotNull(message = "El ramal es obligatorio")
            Integer ramalId,

            @NotNull(message = "Indica si la manguera está activa")
            Boolean activo) {
    }
}
