package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SedeNueva(
        @NotBlank(message = "es obligatorio") @Size(max = 10, message = "máximo 10 caracteres") String codigo,
        @NotBlank(message = "es obligatorio") @Size(max = 100, message = "máximo 100 caracteres") String nombre,
        @NotBlank(message = "es obligatoria") @Size(max = 60, message = "máximo 60 caracteres") String planta) {
}
