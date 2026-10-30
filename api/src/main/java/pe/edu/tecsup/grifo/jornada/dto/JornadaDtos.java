package pe.edu.tecsup.grifo.jornada.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.jornada.Jornada;

public final class JornadaDtos {

    private JornadaDtos() {
    }

    /**
     * Una jornada con sus minutos. segundosTrabajados y ahora (hora del servidor) son para el
     * contador en vivo de la terminal.
     */
    public record JornadaResponse(Integer id, Integer trabajadorId, LocalDate fecha, String turno, boolean programada,
            OffsetDateTime programadoInicio, OffsetDateTime programadoFin, OffsetDateTime entrada,
            OffsetDateTime salida, int minutosTrabajados, int minutosExtra, int minutosFalta, int minutosTardanza,
            long segundosTrabajados, String estado, String cierre, String motivoCorreccion, OffsetDateTime ahora) {

        public static JornadaResponse de(Jornada j, long segundosTrabajados, OffsetDateTime ahora) {
            return new JornadaResponse(j.getId(), j.getTrabajador().getId(), j.getFecha(), j.getTurno().getNombre(),
                    j.isProgramada(), Fechas.enPeru(j.getProgramadoInicio()), Fechas.enPeru(j.getProgramadoFin()),
                    Fechas.enPeru(j.getEntrada()), Fechas.enPeru(j.getSalida()),
                    j.getMinutosTrabajados(), j.getMinutosExtra(), j.getMinutosFalta(), j.getMinutosTardanza(),
                    segundosTrabajados, j.getEstado(), j.getCierre(), j.getMotivoCorreccion(), Fechas.enPeru(ahora));
        }
    }

    /** Corrección del administrador: entrada y salida reales, con el motivo (queda quién y por qué). */
    public record CorreccionRequest(
            @NotNull(message = "Indica la hora de entrada") OffsetDateTime entrada,
            @NotNull(message = "Indica la hora de salida") OffsetDateTime salida,
            @NotBlank(message = "El motivo de la corrección es obligatorio")
            @Size(max = 200, message = "El motivo admite hasta 200 caracteres") String motivo) {
    }
}
