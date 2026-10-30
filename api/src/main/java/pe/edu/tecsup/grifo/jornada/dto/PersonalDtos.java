package pe.edu.tecsup.grifo.jornada.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

public final class PersonalDtos {

    private PersonalDtos() {
    }

    /** Asigna un turno a un trabajador en una fecha; turnoId en null es descanso. */
    public record ProgramacionRequest(@NotNull(message = "Indica el trabajador") Integer trabajadorId,
            @NotNull(message = "Indica la fecha") LocalDate fecha, Short turnoId) {
    }

    /** Copia a la semana que empieza el lunes desde la programación de la semana anterior. */
    public record CopiaDeSemanaRequest(@NotNull(message = "Indica el lunes de la semana") LocalDate desde) {
    }

    public record DiaProgramado(LocalDate fecha, Short turnoId, String turno, boolean trabajada) {
    }

    public record ProgramacionDeTrabajador(Integer trabajadorId, String nombre, List<DiaProgramado> dias) {
    }

    public record ResumenDeTrabajador(Integer trabajadorId, String nombre, String dni, String usuario,
            int diasProgramados, int diasTrabajados, int diasFaltados, int minutosProgramados, int minutosTrabajados,
            int minutosExtra, int minutosFalta, int minutosTardanza, int tardanzas, int promedioMinutosPorDia,
            String calificacion) {
    }

    /** tipo: SIN_CIERRE, JORNADA_LARGA, DESCANSO_CORTO, NO_PROGRAMADA o SESION_DOBLE. */
    public record Anomalia(String tipo, Integer trabajadorId, String trabajador, LocalDate fecha, String detalle) {
    }
}
