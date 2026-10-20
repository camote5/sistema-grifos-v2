package pe.edu.tecsup.grifo.analisis.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

/** Análisis de IA de un reporte (v2, docs/v2/backend.md 4.9). */
public final class AnalisisDtos {

    private AnalisisDtos() {
    }

    /**
     * Un dato del reporte en que se apoya el hallazgo. campo es un JSON Pointer sobre el reporte
     * (por ejemplo /ventas/total o /inventario/0/mermaGal); valor, lo que la IA leyó ahí.
     */
    public record Evidencia(
            @NotBlank(message = "El campo de la evidencia es obligatorio")
            @Pattern(regexp = "^(/[^/]+)+$", message = "El campo es un JSON Pointer, por ejemplo /ventas/total")
            String campo,

            @NotBlank(message = "El valor de la evidencia es obligatorio")
            @Size(max = 100)
            String valor) {
    }

    /** Una anomalía o alerta. Sin evidencias no se acepta: todo hallazgo se apoya en datos del reporte. */
    public record Hallazgo(
            @NotBlank @Pattern(regexp = "ANOMALIA|ALERTA", message = "El tipo debe ser ANOMALIA o ALERTA")
            String tipo,

            @NotBlank @Pattern(regexp = "BAJA|MEDIA|ALTA", message = "La severidad debe ser BAJA, MEDIA o ALTA")
            String severidad,

            @NotBlank @Size(max = 120)
            String titulo,

            @NotBlank @Size(max = 600)
            String detalle,

            @NotEmpty(message = "Cada hallazgo debe citar al menos una evidencia del reporte")
            @Size(max = 10)
            List<@Valid @NotNull Evidencia> evidencias) {
    }

    public record AnalisisRequest(
            @NotBlank @Pattern(regexp = "DIARIO|SEMANAL|MENSUAL", message = "El periodo debe ser DIARIO, SEMANAL o MENSUAL")
            String tipoPeriodo,

            @NotBlank(message = "La clave del periodo es obligatoria")
            @Size(max = 10)
            String periodo,

            Short estacionId,

            @NotBlank(message = "El modelo es obligatorio")
            @Size(max = 60)
            String modelo,

            @NotBlank(message = "El resumen es obligatorio")
            @Size(max = 2000, message = "El resumen admite hasta 2000 caracteres")
            String resumen,

            @NotNull
            @Size(max = 20)
            List<@Valid @NotNull Hallazgo> hallazgos) {
    }

    public record AnalisisResponse(Long id, String tipoPeriodo, String periodo, Short estacionId, String resumen,
            List<Hallazgo> hallazgos, String modelo, OffsetDateTime creadoEn) {
    }
}
