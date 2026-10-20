package pe.edu.tecsup.grifo.caja;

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
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.turno.Turno;
import pe.edu.tecsup.grifo.usuario.Usuario;

/**
 * La caja de un operador en una estación y turno (v2). Se cuadra por operador: lo que vendió y
 * cobró él, en cualquier terminal de la estación. La cierra el administrador al contar el efectivo.
 */
@Entity
@Table(name = "turno_caja")
public class TurnoCaja {

    public static final String ABIERTO = "ABIERTO";
    /** El operador terminó su turno y declaró el efectivo; ya no vende. Espera el cierre. */
    public static final String ENTREGADO = "ENTREGADO";
    public static final String CERRADO = "CERRADO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "operador_id", nullable = false)
    private Usuario operador;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "estacion_id", nullable = false)
    private Estacion estacion;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "turno_id", nullable = false)
    private Turno turno;

    @Column(nullable = false)
    private LocalDate fecha;

    @Column(name = "abierto_en", nullable = false)
    private OffsetDateTime abiertoEn;

    @Column(name = "cerrado_en")
    private OffsetDateTime cerradoEn;

    @Column(name = "monto_inicial", nullable = false, precision = 12, scale = 2)
    private BigDecimal montoInicial;

    @Column(name = "efectivo_esperado", precision = 12, scale = 2)
    private BigDecimal efectivoEsperado;

    @Column(name = "efectivo_contado", precision = 12, scale = 2)
    private BigDecimal efectivoContado;

    @Column(precision = 12, scale = 2)
    private BigDecimal diferencia;

    @Column(name = "efectivo_declarado", precision = 12, scale = 2)
    private BigDecimal efectivoDeclarado;

    @Column(name = "entregado_en")
    private OffsetDateTime entregadoEn;

    @Column(nullable = false, length = 9)
    private String estado = ABIERTO;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cerrado_por")
    private Usuario cerradoPor;

    @Column(length = 200)
    private String observacion;

    protected TurnoCaja() {
    }

    public TurnoCaja(Usuario operador, Estacion estacion, Turno turno, LocalDate fecha, OffsetDateTime abiertoEn,
            BigDecimal montoInicial) {
        this.operador = operador;
        this.estacion = estacion;
        this.turno = turno;
        this.fecha = fecha;
        this.abiertoEn = abiertoEn;
        this.montoInicial = montoInicial;
    }

    /** El operador entrega su caja al terminar el turno, con el efectivo que declara. */
    void entregar(BigDecimal declarado, String observacion, OffsetDateTime ahora) {
        if (!estaAbierta()) {
            throw new ReglaDeNegocioException("La caja " + id + " ya fue entregada");
        }
        this.efectivoDeclarado = declarado;
        this.entregadoEn = ahora;
        this.observacion = observacion;
        this.estado = ENTREGADO;
    }

    /** Cierre del administrador: la diferencia es lo contado menos lo esperado (negativa si falta). */
    void cerrar(BigDecimal esperado, BigDecimal contado, Usuario administrador, String observacion,
            OffsetDateTime ahora) {
        if (estaCerrada()) {
            throw new ReglaDeNegocioException("La caja " + id + " ya está cerrada");
        }
        this.efectivoEsperado = esperado;
        this.efectivoContado = contado;
        this.diferencia = contado.subtract(esperado);
        this.cerradoPor = administrador;
        if (observacion != null) {
            this.observacion = observacion;
        }
        this.cerradoEn = ahora;
        this.estado = CERRADO;
    }

    public boolean estaAbierta() {
        return ABIERTO.equals(estado);
    }

    public boolean estaCerrada() {
        return CERRADO.equals(estado);
    }

    public BigDecimal getEfectivoDeclarado() {
        return efectivoDeclarado;
    }

    public OffsetDateTime getEntregadoEn() {
        return entregadoEn;
    }

    public Integer getId() {
        return id;
    }

    public Usuario getOperador() {
        return operador;
    }

    public Estacion getEstacion() {
        return estacion;
    }

    public Turno getTurno() {
        return turno;
    }

    public LocalDate getFecha() {
        return fecha;
    }

    public OffsetDateTime getAbiertoEn() {
        return abiertoEn;
    }

    public OffsetDateTime getCerradoEn() {
        return cerradoEn;
    }

    public BigDecimal getMontoInicial() {
        return montoInicial;
    }

    public BigDecimal getEfectivoEsperado() {
        return efectivoEsperado;
    }

    public BigDecimal getEfectivoContado() {
        return efectivoContado;
    }

    public BigDecimal getDiferencia() {
        return diferencia;
    }

    public String getEstado() {
        return estado;
    }

    public Usuario getCerradoPor() {
        return cerradoPor;
    }

    public String getObservacion() {
        return observacion;
    }
}
