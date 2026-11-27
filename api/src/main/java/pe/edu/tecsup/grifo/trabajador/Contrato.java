package pe.edu.tecsup.grifo.trabajador;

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
import java.time.temporal.ChronoUnit;
import pe.edu.tecsup.grifo.usuario.Usuario;

/** Un contrato de un trabajador (V33). No se edita: se termina antes y se registra otro. */
@Entity
@Table(name = "contrato_trabajador")
public class Contrato {

    public static final String INDETERMINADO = "INDETERMINADO";
    public static final String PLAZO_FIJO = "PLAZO_FIJO";
    public static final String TIEMPO_PARCIAL = "TIEMPO_PARCIAL";
    public static final String LOCACION_SERVICIOS = "LOCACION_SERVICIOS";
    public static final String PRACTICAS = "PRACTICAS";
    /** Avisa que vence cuando le quedan estos días o menos. */
    public static final int AVISO_DE_VENCIMIENTO = 30;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "trabajador_id", nullable = false, updatable = false)
    private Trabajador trabajador;

    @Column(nullable = false, length = 20, updatable = false)
    private String tipo;

    @Column(nullable = false, length = 60, updatable = false)
    private String cargo;

    @Column(name = "fecha_inicio", nullable = false, updatable = false)
    private LocalDate fechaInicio;

    @Column(name = "fecha_fin", updatable = false)
    private LocalDate fechaFin;

    private LocalDate termino;

    @Column(name = "motivo_termino", length = 200)
    private String motivoTermino;

    @Column(length = 200, updatable = false)
    private String observacion;

    @Column(name = "anulado_en")
    private OffsetDateTime anuladoEn;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "anulado_por")
    private Usuario anuladoPor;

    @Column(name = "motivo_anulacion", length = 200)
    private String motivoAnulacion;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "registrado_por", nullable = false, updatable = false)
    private Usuario registradoPor;

    @Column(name = "creado_en", nullable = false, updatable = false, insertable = false)
    private OffsetDateTime creadoEn;

    protected Contrato() {
    }

    public Contrato(Trabajador trabajador, String tipo, String cargo, LocalDate fechaInicio, LocalDate fechaFin,
            String observacion, Usuario registradoPor) {
        this.trabajador = trabajador;
        this.tipo = tipo;
        this.cargo = cargo;
        this.fechaInicio = fechaInicio;
        this.fechaFin = fechaFin;
        this.observacion = observacion;
        this.registradoPor = registradoPor;
    }

    /** La planilla sale del tipo: así nunca se contradicen. */
    public static String planillaDe(String tipo) {
        return switch (tipo) {
            case LOCACION_SERVICIOS -> "RECIBO_HONORARIOS";
            case PRACTICAS -> "CONVENIO_FORMATIVO";
            default -> "PLANILLA";
        };
    }

    /** Un contrato mal registrado: deja de contar para cruces, ingreso e historial, pero no se borra. */
    public void anular(String motivo, Usuario quien, OffsetDateTime cuando) {
        this.motivoAnulacion = motivo;
        this.anuladoPor = quien;
        this.anuladoEn = cuando;
    }

    public boolean estaAnulado() {
        return anuladoEn != null;
    }

    public void terminar(LocalDate fecha, String motivo) {
        this.termino = fecha;
        this.motivoTermino = motivo;
    }

    /** Hasta cuándo rige de verdad: el término si se terminó antes; si no, su fin (null si no tiene). */
    public LocalDate finEfectivo() {
        return termino != null ? termino : fechaFin;
    }

    /** FUTURO, VIGENTE, VENCIDO o TERMINADO, según hoy. El último día de un contrato todavía es vigente. */
    public String estadoEn(LocalDate hoy) {
        if (estaAnulado()) {
            return "ANULADO";
        }
        if (fechaInicio.isAfter(hoy)) {
            return "FUTURO";
        }
        if (termino != null && termino.isBefore(hoy)) {
            return "TERMINADO";
        }
        return finEfectivo() != null && finEfectivo().isBefore(hoy) ? "VENCIDO" : "VIGENTE";
    }

    public boolean seCruzaCon(LocalDate inicio, LocalDate fin) {
        if (estaAnulado()) {
            return false;
        }
        LocalDate propioFin = finEfectivo();
        return (propioFin == null || !inicio.isAfter(propioFin)) && (fin == null || !fin.isBefore(fechaInicio));
    }

    public Integer duracionMeses() {
        return fechaFin == null ? null : (int) ChronoUnit.MONTHS.between(fechaInicio, fechaFin.plusDays(1));
    }

    /** La duración pactada en días (para un contrato de menos de un mes, «0 meses» no dice nada). */
    public Integer duracionDias() {
        return fechaFin == null ? null : (int) ChronoUnit.DAYS.between(fechaInicio, fechaFin) + 1;
    }

    public String getMotivoAnulacion() {
        return motivoAnulacion;
    }

    public Integer getId() {
        return id;
    }

    public Trabajador getTrabajador() {
        return trabajador;
    }

    public String getTipo() {
        return tipo;
    }

    public String getCargo() {
        return cargo;
    }

    public LocalDate getFechaInicio() {
        return fechaInicio;
    }

    public LocalDate getFechaFin() {
        return fechaFin;
    }

    public LocalDate getTermino() {
        return termino;
    }

    public String getMotivoTermino() {
        return motivoTermino;
    }

    public String getObservacion() {
        return observacion;
    }

    public Usuario getRegistradoPor() {
        return registradoPor;
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }
}
