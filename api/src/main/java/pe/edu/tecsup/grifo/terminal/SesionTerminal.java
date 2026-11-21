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
import pe.edu.tecsup.grifo.usuario.Usuario;

/**
 * Un inicio de sesión en una terminal: quién, dónde, desde y hasta cuándo (v2). Con esto el
 * sistema muestra en qué terminal trabajó cada operador. El ingreso de un operador empieza
 * PENDIENTE hasta que el administrador lo aprueba o lo rechaza (4.2).
 */
@Entity
@Table(name = "sesion_terminal")
public class SesionTerminal {

    public static final String SALIDA = "SALIDA";
    public static final String REEMPLAZADA = "REEMPLAZADA";
    public static final String CERRADA_ADMIN = "CERRADA_ADMIN";
    public static final String RECHAZADA = "RECHAZADA";
    /** El token venció sin cerrar la sesión; se cierra al volver a entrar (V16). */
    public static final String VENCIDA = "VENCIDA";
    /** Su cookie de renovación del navegador llegó reusada: se revocó la familia y se cierra (V28). */
    public static final String REVOCADA = "REVOCADA";

    // Estado del ingreso.
    public static final String PENDIENTE = "PENDIENTE";
    public static final String APROBADA = "APROBADA";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "terminal_id", nullable = false)
    private Terminal terminal;

    @Column(nullable = false)
    private OffsetDateTime inicio;

    private OffsetDateTime fin;

    @Column(name = "motivo_fin", length = 13)
    private String motivoFin;

    @Column(nullable = false, length = 9)
    private String estado;

    @Column(name = "resuelta_por")
    private Integer resueltaPor;

    @Column(name = "resuelta_en")
    private OffsetDateTime resueltaEn;

    @Column(name = "motivo_rechazo", length = 200)
    private String motivoRechazo;

    /** La jornada a la que pertenece (V16); null si la cuenta no controla horas. */
    @Column(name = "asistencia_id")
    private Integer jornadaId;

    /** Hasta cuándo vale su token (V16): se fija al entrar y se mueve al renovarlo. */
    @Column(name = "vence_en")
    private OffsetDateTime venceEn;

    protected SesionTerminal() {
    }

    public SesionTerminal(Usuario usuario, Terminal terminal, OffsetDateTime inicio) {
        this(usuario, terminal, inicio, APROBADA);
    }

    public SesionTerminal(Usuario usuario, Terminal terminal, OffsetDateTime inicio, String estado) {
        this.usuario = usuario;
        this.terminal = terminal;
        this.inicio = inicio;
        this.estado = estado;
    }

    void aprobar(Integer administrador, OffsetDateTime ahora) {
        this.estado = APROBADA;
        this.resueltaPor = administrador;
        this.resueltaEn = ahora;
    }

    /** Rechazar también cierra la sesión: el operador vuelve a la pantalla de ingreso. */
    void rechazar(Integer administrador, OffsetDateTime ahora, String motivo) {
        this.estado = RECHAZADA;
        this.resueltaPor = administrador;
        this.resueltaEn = ahora;
        this.motivoRechazo = motivo;
        cerrar(ahora, RECHAZADA);
    }

    public void cerrar(OffsetDateTime ahora, String motivo) {
        this.fin = ahora;
        this.motivoFin = motivo;
    }

    public Long getId() {
        return id;
    }

    public Usuario getUsuario() {
        return usuario;
    }

    public Terminal getTerminal() {
        return terminal;
    }

    public OffsetDateTime getInicio() {
        return inicio;
    }

    public OffsetDateTime getFin() {
        return fin;
    }

    public String getMotivoFin() {
        return motivoFin;
    }

    public boolean estaAbierta() {
        return fin == null;
    }

    public String getEstado() {
        return estado;
    }

    public boolean estaPendiente() {
        return PENDIENTE.equals(estado);
    }

    public boolean estaAprobada() {
        return APROBADA.equals(estado);
    }

    public String getMotivoRechazo() {
        return motivoRechazo;
    }

    void venceEl(OffsetDateTime venceEn) {
        this.venceEn = venceEn;
    }

    /** El vencimiento de su token; las sesiones anteriores a V16 vencen a la duración desde su inicio. */
    public OffsetDateTime vencimiento(java.time.Duration duracionToken) {
        return venceEn != null ? venceEn : inicio.plus(duracionToken);
    }

    public Integer getJornadaId() {
        return jornadaId;
    }

    public void asignarJornada(Integer jornadaId) {
        this.jornadaId = jornadaId;
    }
}
