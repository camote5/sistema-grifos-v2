package pe.edu.tecsup.grifo.auth.dto;

import java.time.LocalTime;
import java.util.List;
import pe.edu.tecsup.grifo.turno.Turno;

/**
 * Lo que la pantalla de ingreso de la terminal muestra del equipo antes de entrar: quién es, dónde está, qué
 * mangueras atiende y qué turno corre. islaCodigo es null si la terminal no tiene isla; turno, si ningún
 * turno contiene la hora actual.
 */
public record EquipoDeTerminal(Integer terminalId, String codigo, String nombre, String islaCodigo,
        String estacionCodigo, String estacionNombre, List<Short> mangueras, TurnoDelMomento turno) {

    /** El turno cuyo horario contiene la hora actual de Lima. */
    public record TurnoDelMomento(String nombre, LocalTime horaInicio, LocalTime horaFin) {

        public static TurnoDelMomento de(Turno turno) {
            return new TurnoDelMomento(turno.getNombre(), turno.getHoraInicio(), turno.getHoraFin());
        }
    }
}
