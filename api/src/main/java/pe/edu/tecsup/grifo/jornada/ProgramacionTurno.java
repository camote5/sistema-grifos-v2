package pe.edu.tecsup.grifo.jornada;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.trabajador.Trabajador;
import pe.edu.tecsup.grifo.turno.Turno;

/** El turno que le toca a un trabajador en una fecha (V16). Un día sin programación es descanso. */
@Entity
@Table(name = "programacion_turno")
public class ProgramacionTurno {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "trabajador_id", nullable = false)
    private Trabajador trabajador;

    @Column(nullable = false)
    private LocalDate fecha;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "turno_id", nullable = false)
    private Turno turno;

    @Column(name = "registrado_por", nullable = false)
    private Integer registradoPor;

    @Column(name = "creado_en", nullable = false)
    private OffsetDateTime creadoEn;

    protected ProgramacionTurno() {
    }

    public ProgramacionTurno(Trabajador trabajador, LocalDate fecha, Turno turno, Integer registradoPor) {
        this.trabajador = trabajador;
        this.fecha = fecha;
        this.turno = turno;
        this.registradoPor = registradoPor;
        this.creadoEn = Fechas.ahora();
    }

    void cambiarTurno(Turno turno, Integer registradoPor) {
        this.turno = turno;
        this.registradoPor = registradoPor;
        this.creadoEn = Fechas.ahora();
    }

    public Integer getId() {
        return id;
    }

    public Trabajador getTrabajador() {
        return trabajador;
    }

    public LocalDate getFecha() {
        return fecha;
    }

    public Turno getTurno() {
        return turno;
    }
}
