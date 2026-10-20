package pe.edu.tecsup.grifo.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegistroRequest(
        @NotBlank(message = "El usuario es obligatorio")
        @Size(min = 3, max = 40, message = "El usuario debe tener entre 3 y 40 caracteres")
        @Pattern(regexp = "^[a-z0-9._-]+$",
                message = "El usuario solo admite minúsculas, números, punto, guion y guion bajo")
        String username,

        @Email(message = "El correo no tiene un formato válido")
        @Size(max = 120)
        String email,

        // BCrypt solo usa los primeros 72 bytes: más largo daría una falsa sensación de seguridad.
        @NotBlank(message = "La contraseña es obligatoria")
        @Size(min = 8, max = 72, message = "La contraseña debe tener entre 8 y 72 caracteres")
        String password,

        @NotBlank(message = "El rol es obligatorio")
        @Pattern(regexp = "ADMIN|OPERADOR|DUENO|REPORTES",
                message = "El rol debe ser ADMIN, OPERADOR, DUENO o REPORTES")
        String rol,

        /** Obligatorio para un OPERADOR (v2). */
        Integer trabajadorId) {

    public RegistroRequest(String username, String email, String password, String rol) {
        this(username, email, password, rol, null);
    }
}
