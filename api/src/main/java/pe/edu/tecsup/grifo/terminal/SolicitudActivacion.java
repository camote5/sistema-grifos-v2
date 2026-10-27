package pe.edu.tecsup.grifo.terminal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;

/**
 * Un equipo pide activarse como terminal (V14, docs/v2/backend.md 4.1). La terminal la asigna el
 * administrador al aprobar. Solo se guardan hashes: el secreto lo tiene el navegador que pidió y el
 * código, el administrador, que lo entrega al personal.
 */
@Entity
@Table(name = "solicitud_activacion")
public class SolicitudActivacion {

    public static final String PENDIENTE = "PENDIENTE";
    public static final String APROBADA = "APROBADA";
    public static final String RECHAZADA = "RECHAZADA";
    public static final String USADA = "USADA";
    public static final String ANULADA = "ANULADA";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 50)
    private String referencia;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "terminal_id")
    private Terminal terminal;

    @Column(name = "secreto_hash", nullable = false, length = 64)
    private String secretoHash;

    @Column(name = "codigo_hash", length = 64)
    private String codigoHash;

    @Column(nullable = false, length = 9)
    private String estado = PENDIENTE;

    @Column(nullable = false)
    private short intentos;

    @Column(name = "creada_en", nullable = false)
    private OffsetDateTime creadaEn;

    @Column(name = "vence_en", nullable = false)
    private OffsetDateTime venceEn;

    @Column(name = "resuelta_por")
    private Integer resueltaPor;

    @Column(name = "resuelta_en")
    private OffsetDateTime resueltaEn;

    @Column(name = "motivo_rechazo", length = 200)
    private String motivoRechazo;

    protected SolicitudActivacion() {
    }

    SolicitudActivacion(String referencia, String secretoHash, OffsetDateTime ahora, OffsetDateTime vence) {
        this.referencia = referencia;
        this.secretoHash = secretoHash;
        this.creadaEn = ahora;
        this.venceEn = vence;
    }

    void aprobar(Terminal terminal, String codigoHash, Integer administrador, OffsetDateTime ahora,
            OffsetDateTime vence) {
        this.terminal = terminal;
        this.estado = APROBADA;
        this.codigoHash = codigoHash;
        this.resueltaPor = administrador;
        this.resueltaEn = ahora;
        this.venceEn = vence;
    }

    void rechazar(Integer administrador, OffsetDateTime ahora, String motivo) {
        this.estado = RECHAZADA;
        this.resueltaPor = administrador;
        this.resueltaEn = ahora;
        this.motivoRechazo = motivo;
    }

    void anular() {
        this.estado = ANULADA;
    }

    void usar() {
        this.estado = USADA;
    }

    /** Cuenta un código incorrecto y devuelve cuántos intentos quedan; sin intentos, se anula. */
    int fallar(int maximo) {
        intentos++;
        if (intentos >= maximo) {
            estado = ANULADA;
            return 0;
        }
        return maximo - intentos;
    }

    /** Pendiente o aprobada sin usar, y sin vencer. */
    boolean estaAbierta(OffsetDateTime ahora) {
        return (PENDIENTE.equals(estado) || APROBADA.equals(estado)) && venceEn.isAfter(ahora);
    }

    public Long getId() {
        return id;
    }

    public String getReferencia() {
        return referencia;
    }

    public Terminal getTerminal() {
        return terminal;
    }

    public String getSecretoHash() {
        return secretoHash;
    }

    public String getCodigoHash() {
        return codigoHash;
    }

    public String getEstado() {
        return estado;
    }

    public OffsetDateTime getCreadaEn() {
        return creadaEn;
    }

    public OffsetDateTime getVenceEn() {
        return venceEn;
    }

    public String getMotivoRechazo() {
        return motivoRechazo;
    }
}
