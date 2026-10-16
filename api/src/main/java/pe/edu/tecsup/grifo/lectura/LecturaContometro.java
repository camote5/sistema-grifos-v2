package pe.edu.tecsup.grifo.lectura;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.LocalDate;
import pe.edu.tecsup.grifo.isla.Manguera;
import pe.edu.tecsup.grifo.turno.Turno;

/**
 * Lecturas del contómetro de una manguera en un turno (GRIFO-32): la inicial al abrir el turno
 * y la final al cerrarlo. La diferencia son los galones despachados por esa manguera.
 * La base impide repetir manguera, fecha y turno, y que la final sea menor que la inicial.
 */
@Entity
@Table(name = "lectura_contometro")
public class LecturaContometro {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "manguera_id", nullable = false)
    private Manguera manguera;

    @Column(nullable = false)
    private LocalDate fecha;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "turno_id", nullable = false)
    private Turno turno;

    @Column(name = "lectura_inicial", nullable = false, precision = 14, scale = 3)
    private BigDecimal lecturaInicial;

    @Column(name = "lectura_final", precision = 14, scale = 3)
    private BigDecimal lecturaFinal;

    @Column(name = "registrado_por", nullable = false)
    private Integer registradoPor;

    protected LecturaContometro() {
    }

    public LecturaContometro(Manguera manguera, LocalDate fecha, Turno turno, BigDecimal lecturaInicial,
            Integer registradoPor) {
        this.manguera = manguera;
        this.fecha = fecha;
        this.turno = turno;
        this.lecturaInicial = lecturaInicial;
        this.registradoPor = registradoPor;
    }

    public void cerrar(BigDecimal lecturaFinal) {
        this.lecturaFinal = lecturaFinal;
    }

    public boolean estaCerrada() {
        return lecturaFinal != null;
    }

    /** Galones despachados en el turno; null mientras la lectura no se cierre. */
    public BigDecimal galonesDespachados() {
        return lecturaFinal == null ? null : lecturaFinal.subtract(lecturaInicial);
    }

    public Integer getId() {
        return id;
    }

    public Manguera getManguera() {
        return manguera;
    }

    public LocalDate getFecha() {
        return fecha;
    }

    public Turno getTurno() {
        return turno;
    }

    public BigDecimal getLecturaInicial() {
        return lecturaInicial;
    }

    public BigDecimal getLecturaFinal() {
        return lecturaFinal;
    }

    public Integer getRegistradoPor() {
        return registradoPor;
    }
}
