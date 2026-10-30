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
import pe.edu.tecsup.grifo.trabajador.Trabajador;
import pe.edu.tecsup.grifo.turno.Turno;

/**
 * Una jornada: el turno que trabajó una persona, desde su primer ingreso hasta «Cerrar turno»
 * (V16, tabla asistencia). Guarda el turno programado, si lo había, y los minutos exactos
 * trabajados, extra, en falta y de tardanza. Una sola abierta por trabajador.
 */
@Entity
@Table(name = "asistencia")
public class Jornada {

    public static final String ABIERTA = "ABIERTA";
    public static final String CERRADA = "CERRADA";

    // Cómo se cerró.
    public static final String TRABAJADOR = "TRABAJADOR";
    public static final String ADMINISTRADOR = "ADMINISTRADOR";
    public static final String SIN_CIERRE = "SIN_CIERRE";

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

    @Column(name = "hora_entrada")
    private OffsetDateTime entrada;

    @Column(name = "hora_salida")
    private OffsetDateTime salida;

    @Column(nullable = false)
    private boolean programada;

    @Column(name = "programado_inicio")
    private OffsetDateTime programadoInicio;

    @Column(name = "programado_fin")
    private OffsetDateTime programadoFin;

    @Column(nullable = false, length = 7)
    private String estado;

    @Column(length = 13)
    private String cierre;

    @Column(name = "minutos_trabajados", nullable = false)
    private int minutosTrabajados;

    @Column(name = "minutos_extra", nullable = false)
    private int minutosExtra;

    @Column(name = "minutos_falta", nullable = false)
    private int minutosFalta;

    @Column(name = "minutos_tardanza", nullable = false)
    private int minutosTardanza;

    @Column(name = "cerrada_por")
    private Integer cerradaPor;

    @Column(name = "motivo_correccion", length = 200)
    private String motivoCorreccion;

    protected Jornada() {
    }

    /** programadoInicio y programadoFin en null: jornada no programada (todo es extra). */
    public Jornada(Trabajador trabajador, LocalDate fecha, Turno turno, OffsetDateTime programadoInicio,
            OffsetDateTime programadoFin, OffsetDateTime entrada) {
        this.trabajador = trabajador;
        this.fecha = fecha;
        this.turno = turno;
        this.programada = programadoInicio != null;
        this.programadoInicio = programadoInicio;
        this.programadoFin = programadoFin;
        this.entrada = entrada;
        this.estado = ABIERTA;
    }

    void aplicar(CalculoDeJornada.Minutos minutos) {
        this.minutosTrabajados = minutos.trabajados();
        this.minutosExtra = minutos.extra();
        this.minutosFalta = minutos.falta();
        this.minutosTardanza = minutos.tardanza();
    }

    void cerrar(OffsetDateTime salida, String cierre, Integer cerradaPor) {
        this.salida = salida;
        this.estado = CERRADA;
        this.cierre = cierre;
        this.cerradaPor = cerradaPor;
    }

    /** Corrección del administrador: queda quién y por qué. */
    void corregir(OffsetDateTime entrada, OffsetDateTime salida, Integer administrador, String motivo) {
        this.entrada = entrada;
        cerrar(salida, ADMINISTRADOR, administrador);
        this.motivoCorreccion = motivo;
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

    public OffsetDateTime getEntrada() {
        return entrada;
    }

    public OffsetDateTime getSalida() {
        return salida;
    }

    public boolean isProgramada() {
        return programada;
    }

    public OffsetDateTime getProgramadoInicio() {
        return programadoInicio;
    }

    public OffsetDateTime getProgramadoFin() {
        return programadoFin;
    }

    public String getEstado() {
        return estado;
    }

    public boolean estaAbierta() {
        return ABIERTA.equals(estado);
    }

    public String getCierre() {
        return cierre;
    }

    public int getMinutosTrabajados() {
        return minutosTrabajados;
    }

    public int getMinutosExtra() {
        return minutosExtra;
    }

    public int getMinutosFalta() {
        return minutosFalta;
    }

    public int getMinutosTardanza() {
        return minutosTardanza;
    }

    public Integer getCerradaPor() {
        return cerradaPor;
    }

    public String getMotivoCorreccion() {
        return motivoCorreccion;
    }
}
