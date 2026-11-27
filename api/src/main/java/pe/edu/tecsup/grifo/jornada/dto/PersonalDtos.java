package pe.edu.tecsup.grifo.jornada.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

public final class PersonalDtos {

    private PersonalDtos() {
    }

    /**
     * Asigna un turno a un trabajador en una fecha; turnoId en null es descanso. Un día pasado (sin
     * jornada) solo se cambia con motivo, por ejemplo una falta justificada.
     */
    public record ProgramacionRequest(@NotNull(message = "Indica el trabajador") Integer trabajadorId,
            @NotNull(message = "Indica la fecha") LocalDate fecha, Short turnoId,
            @Size(max = 200, message = "El motivo admite hasta 200 caracteres") String motivo) {
    }

    /** Copia a la semana que empieza el lunes desde la programación de la semana anterior. */
    public record CopiaDeSemanaRequest(@NotNull(message = "Indica el lunes de la semana") LocalDate desde) {
    }

    /** Un turno de la cuadrícula (V1: Mañana, Tarde y Noche). */
    public record TurnoResponse(Short id, String nombre, LocalTime horaInicio, LocalTime horaFin) {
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

    /** Un contrato y lo que pasó durante él (null si todavía no empieza). */
    public record ContratoConResumen(pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.ContratoResponse contrato,
            ResumenDeTrabajador resumen) {
    }

    /** Desde su ingreso hasta el fin del contrato vigente o hoy (4.24); porContrato, del más reciente al más antiguo. */
    public record HistorialLaboralResponse(Integer trabajadorId, String nombre, java.time.LocalDate fechaIngreso,
            java.time.LocalDate desde, java.time.LocalDate hasta, int diasComoEmpleado,
            pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.ContratoResponse contratoVigente,
            ResumenDeTrabajador total, java.util.List<ContratoConResumen> porContrato) {
    }

    /** tipo: SIN_CIERRE, JORNADA_LARGA, DESCANSO_CORTO, NO_PROGRAMADA o SESION_DOBLE. */
    public record Anomalia(String tipo, Integer trabajadorId, String trabajador, LocalDate fecha, String detalle) {
    }
}
