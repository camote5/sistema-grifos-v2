package pe.edu.tecsup.grifo.trabajador.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.trabajador.Contrato;

/** Contratos del personal (docs/v2/backend.md 4.24). */
public final class ContratoDtos {

    private ContratoDtos() {
    }

    public record ContratoRequest(
            @NotBlank(message = "Elige el tipo de contrato")
            @Pattern(regexp = "INDETERMINADO|PLAZO_FIJO|TIEMPO_PARCIAL|LOCACION_SERVICIOS|PRACTICAS",
                    message = "El tipo de contrato no existe")
            String tipo,

            @NotBlank(message = "Indica el cargo")
            @Size(max = 60, message = "El cargo admite hasta 60 caracteres")
            String cargo,

            @NotNull(message = "Indica la fecha de inicio")
            LocalDate fechaInicio,

            /** Según el tipo: obligatoria, opcional (tiempo parcial) o prohibida (indeterminado). */
            LocalDate fechaFin,

            @Size(max = 200, message = "La observación admite hasta 200 caracteres")
            String observacion) {
    }

    public record AnulacionRequest(
            @NotBlank(message = "Indica por qué se anula")
            @Size(max = 200, message = "El motivo admite hasta 200 caracteres")
            String motivo) {
    }

    public record TerminoRequest(
            @NotNull(message = "Indica la fecha de término")
            LocalDate fecha,

            @NotBlank(message = "Indica el motivo")
            @Size(max = 200, message = "El motivo admite hasta 200 caracteres")
            String motivo) {
    }

    /** estado: FUTURO, VIGENTE, VENCIDO, TERMINADO o ANULADO. venceEnDias solo si está vigente y tiene fin. */
    public record ContratoResponse(Integer id, String tipo, String planilla, String cargo, LocalDate fechaInicio,
            LocalDate fechaFin, LocalDate termino, String motivoTermino, LocalDate finEfectivo, Integer duracionMeses,
            Integer duracionDias, String estado, Integer venceEnDias, boolean vencePronto, String observacion,
            String registradoPor, String motivoAnulacion) {

        public static ContratoResponse de(Contrato c) {
            LocalDate hoy = LocalDate.now(Fechas.ZONA);
            String estado = c.estadoEn(hoy);
            Integer vence = "VIGENTE".equals(estado) && c.finEfectivo() != null
                    ? (int) ChronoUnit.DAYS.between(hoy, c.finEfectivo()) : null;
            return new ContratoResponse(c.getId(), c.getTipo(), Contrato.planillaDe(c.getTipo()), c.getCargo(),
                    c.getFechaInicio(), c.getFechaFin(), c.getTermino(), c.getMotivoTermino(), c.finEfectivo(),
                    c.duracionMeses(), c.duracionDias(), estado, vence,
                    vence != null && vence <= Contrato.AVISO_DE_VENCIMIENTO, c.getObservacion(),
                    c.getRegistradoPor().getUsername(), c.getMotivoAnulacion());
        }
    }
}
