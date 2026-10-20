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
 * sistema muestra en qué terminal trabajó cada operador.
 */
@Entity
@Table(name = "sesion_terminal")
public class SesionTerminal {

    public static final String SALIDA = "SALIDA";
    public static final String REEMPLAZADA = "REEMPLAZADA";
    public static final String CERRADA_ADMIN = "CERRADA_ADMIN";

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

    protected SesionTerminal() {
    }

    public SesionTerminal(Usuario usuario, Terminal terminal, OffsetDateTime inicio) {
        this.usuario = usuario;
        this.terminal = terminal;
        this.inicio = inicio;
    }

    void cerrar(OffsetDateTime ahora, String motivo) {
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
}
