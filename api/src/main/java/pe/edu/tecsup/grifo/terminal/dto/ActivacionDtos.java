package pe.edu.tecsup.grifo.terminal.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.terminal.SolicitudActivacion;

/** Activación de equipos como terminales (V14, docs/v2/backend.md 4.1). */
public final class ActivacionDtos {

    private ActivacionDtos() {
    }

    /** La referencia ayuda al administrador a reconocer el equipo, por ejemplo «PC caja isla 2». */
    public record SolicitudRequest(
            @NotBlank(message = "Escribe una referencia del equipo")
            @Size(max = 50, message = "La referencia admite hasta 50 caracteres")
            String referencia) {
    }

    /** El secreto se entrega una sola vez: el navegador lo guarda para canjear el código. */
    public record SolicitudCreada(Long solicitudId, String secreto, OffsetDateTime venceEn) {
    }

    /** Lo que ve el administrador de cada solicitud pendiente. */
    public record ActivacionPendiente(Long id, String referencia, OffsetDateTime creadaEn, OffsetDateTime venceEn) {

        public static ActivacionPendiente de(SolicitudActivacion s) {
            return new ActivacionPendiente(s.getId(), s.getReferencia(), Fechas.enPeru(s.getCreadaEn()),
                    Fechas.enPeru(s.getVenceEn()));
        }
    }

    public record AprobacionRequest(
            @NotNull(message = "Elige la terminal")
            Integer terminalId) {
    }

    /**
     * El código de activación: el administrador lo ve una sola vez y se lo da al personal.
     * reemplaza: la terminal ya tenía un equipo; al canjear el código, ese equipo deja de servir.
     */
    public record CodigoDeActivacion(Long solicitudId, String codigo, OffsetDateTime venceEn, String terminalCodigo,
            String terminalNombre, String islaCodigo, boolean reemplaza) {
    }

    public record CanjeRequest(
            @NotNull(message = "Falta la solicitud")
            Long solicitudId,

            @NotBlank(message = "Falta el secreto del equipo")
            @Size(max = 100, message = "El secreto del equipo no es válido")
            String secreto,

            @NotBlank(message = "Escribe el código de activación")
            @Size(max = 20, message = "El código de activación no es válido")
            String codigo) {
    }

    /**
     * Un equipo que tuvo la terminal (V22). estado: VINCULADO (el que entra hoy), REEMPLAZADO (otro equipo
     * se activó después) o DESVINCULADO (el administrador le quitó la terminal).
     */
    public record EquipoResponse(Long solicitudId, String referencia, String estado, String aprobadaPor,
            OffsetDateTime aprobadaEn, OffsetDateTime activadaEn, String desvinculadoPor,
            OffsetDateTime desvinculadoEn) {
    }
}
