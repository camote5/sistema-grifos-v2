package pe.edu.tecsup.grifo.trabajador.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import pe.edu.tecsup.grifo.trabajador.Trabajador;
import pe.edu.tecsup.grifo.usuario.Usuario;

/** Trabajadores (v2). */
public final class TrabajadorDtos {

    private TrabajadorDtos() {
    }

    public record TrabajadorRequest(
            @NotBlank(message = "El DNI es obligatorio")
            @Pattern(regexp = "^\\d{8}$", message = "El DNI tiene 8 dígitos")
            String dni,

            @NotBlank(message = "Los nombres son obligatorios")
            @Size(max = 80, message = "Los nombres admiten hasta 80 caracteres")
            String nombres,

            @NotBlank(message = "Los apellidos son obligatorios")
            @Size(max = 80, message = "Los apellidos admiten hasta 80 caracteres")
            String apellidos,

            @Pattern(regexp = "^\\+?\\d{6,15}$", message = "El teléfono admite de 6 a 15 dígitos")
            String telefono,

            /** Sin fecha, hoy. */
            @PastOrPresent(message = "La fecha de ingreso no puede ser futura")
            LocalDate fechaIngreso) {
    }

    public record TrabajadorActualizacion(
            @NotBlank(message = "Los nombres son obligatorios")
            @Size(max = 80, message = "Los nombres admiten hasta 80 caracteres")
            String nombres,

            @NotBlank(message = "Los apellidos son obligatorios")
            @Size(max = 80, message = "Los apellidos admiten hasta 80 caracteres")
            String apellidos,

            @Pattern(regexp = "^\\+?\\d{6,15}$", message = "El teléfono admite de 6 a 15 dígitos")
            String telefono,

            @NotNull(message = "Indica si el trabajador está activo")
            Boolean activo) {
    }

    /** usuarioId y username: la cuenta vinculada, si tiene. contratoVigente: el que rige hoy, si hay (4.24). */
    public record TrabajadorResponse(Integer id, String dni, String nombres, String apellidos, String nombreCompleto,
            String telefono, LocalDate fechaIngreso, boolean activo, Integer usuarioId, String username,
            ContratoDtos.ContratoResponse contratoVigente) {

        public static TrabajadorResponse de(Trabajador t, Usuario usuario, ContratoDtos.ContratoResponse contrato) {
            return new TrabajadorResponse(t.getId(), t.getDni(), t.getNombres(), t.getApellidos(), t.nombreCompleto(),
                    t.getTelefono(), t.getFechaIngreso(), t.estaActivo(), usuario == null ? null : usuario.getId(),
                    usuario == null ? null : usuario.getUsername(), contrato);
        }
    }
}
