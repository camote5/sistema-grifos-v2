package pe.edu.tecsup.grifo.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** La credencial secreta de una terminal activada. Va en el cuerpo, nunca en la URL. */
public record CredencialDeTerminal(
        @NotBlank(message = "La credencial de la terminal es obligatoria")
        @Size(max = 100, message = "La credencial de la terminal no es válida")
        String terminal) {
}
