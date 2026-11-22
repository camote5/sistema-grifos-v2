package pe.edu.tecsup.grifo.auth.dto;

import jakarta.validation.constraints.Size;

/** La credencial secreta de una terminal activada. Va en el cuerpo, nunca en la URL; el navegador la manda en la cookie y el cuerpo puede venir sin ella. */
public record CredencialDeTerminal(
        @Size(max = 100, message = "La credencial de la terminal no es válida")
        String terminal) {
}
