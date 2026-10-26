package pe.edu.tecsup.grifo.usuario.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;

/** Gestión de usuarios por el administrador (v2). */
public final class UsuarioDtos {

    private UsuarioDtos() {
    }

    public record UsuarioRequest(
            @NotBlank(message = "El usuario es obligatorio")
            @Size(min = 3, max = 40, message = "El usuario debe tener entre 3 y 40 caracteres")
            @Pattern(regexp = "^[A-Za-z0-9._-]+$",
                    message = "El usuario solo admite letras, números, punto, guion y guion bajo")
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

            /** Obligatorio para un OPERADOR: el despacho registra qué trabajador atendió. */
            Integer trabajadorId) {
    }

    public record UsuarioActualizacion(
            @Email(message = "El correo no tiene un formato válido")
            @Size(max = 120)
            String email,

            @NotBlank(message = "El rol es obligatorio")
            @Pattern(regexp = "ADMIN|OPERADOR|DUENO|REPORTES",
                    message = "El rol debe ser ADMIN, OPERADOR, DUENO o REPORTES")
            String rol,

            Integer trabajadorId,

            @NotNull(message = "Indica si el usuario está activo")
            Boolean activo) {
    }

    public record ClaveRequest(
            @NotBlank(message = "La contraseña es obligatoria")
            @Size(min = 8, max = 72, message = "La contraseña debe tener entre 8 y 72 caracteres")
            String password) {
    }

    /** El PIN con que el operador entra a una terminal activada (v2, 4.2). */
    public record PinRequest(
            @NotBlank(message = "El PIN es obligatorio")
            @Pattern(regexp = "\\d{4,6}", message = "El PIN tiene de 4 a 6 dígitos")
            String pin) {
    }

    public record CambioDeClaveRequest(
            @NotBlank(message = "La contraseña actual es obligatoria")
            String actual,

            @NotBlank(message = "La contraseña nueva es obligatoria")
            @Size(min = 8, max = 72, message = "La contraseña debe tener entre 8 y 72 caracteres")
            String nueva) {
    }

    /** Dónde está trabajando ahora el usuario, si tiene una sesión abierta en una terminal. */
    public record SesionActual(Long sesionId, Integer terminalId, String terminalCodigo, OffsetDateTime desde) {
    }

    public record UsuarioDetalle(Integer id, String username, String email, String rol, boolean activo,
            Integer trabajadorId, String trabajador, OffsetDateTime creadoEn, SesionActual sesion, boolean tienePin) {
    }
}
