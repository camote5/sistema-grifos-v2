package pe.edu.tecsup.grifo.turno;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalTime;

/** Turno de trabajo: Mañana, Tarde o Noche. Lo crea la migración (GRIFO-12); solo se lee. */
@Entity
@Table(name = "turno")
public class Turno {

    @Id
    private Short id;

    @Column(nullable = false, unique = true, length = 30)
    private String nombre;

    @Column(name = "hora_inicio", nullable = false)
    private LocalTime horaInicio;

    @Column(name = "hora_fin", nullable = false)
    private LocalTime horaFin;

    protected Turno() {
    }

    public Short getId() {
        return id;
    }

    public String getNombre() {
        return nombre;
    }

    public LocalTime getHoraInicio() {
        return horaInicio;
    }

    public LocalTime getHoraFin() {
        return horaFin;
    }

    /** Si la hora cae en este turno. El turno noche cruza la medianoche (22:00 a 06:00). */
    public boolean incluye(LocalTime hora) {
        if (horaInicio.isBefore(horaFin)) {
            return !hora.isBefore(horaInicio) && hora.isBefore(horaFin);
        }
        return !hora.isBefore(horaInicio) || hora.isBefore(horaFin);
    }
}
