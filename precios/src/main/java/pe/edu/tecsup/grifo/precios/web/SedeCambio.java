package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record SedeCambio(
        @NotBlank(message = "es obligatorio") @Size(max = 100, message = "máximo 100 caracteres") String nombre,
        @NotBlank(message = "es obligatoria") @Size(max = 60, message = "máximo 60 caracteres") String planta,
        @NotNull(message = "es obligatorio") Boolean activa) {
}
