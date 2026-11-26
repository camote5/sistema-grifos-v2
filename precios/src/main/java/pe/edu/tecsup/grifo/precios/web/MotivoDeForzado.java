package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record MotivoDeForzado(
        @NotBlank(message = "es obligatorio") @Size(min = 5, max = 200, message = "debe tener entre 5 y 200 caracteres")
        String motivo) {
}
