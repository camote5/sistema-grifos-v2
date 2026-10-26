package pe.edu.tecsup.grifo.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Ingreso del operador en una terminal activada (v2, docs/v2/backend.md 4.2): la credencial del
 * equipo, el operador que tocó su nombre y su PIN.
 */
public record LoginPinRequest(
        @NotBlank(message = "La credencial de la terminal es obligatoria")
        @Size(max = 100, message = "La credencial de la terminal no es válida")
        String terminal,

        @NotNull(message = "Elige al operador")
        Integer usuarioId,

        @NotBlank(message = "El PIN es obligatorio")
        @Pattern(regexp = "\\d{4,6}", message = "El PIN tiene de 4 a 6 dígitos")
        String pin) {
}
