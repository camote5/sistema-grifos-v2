package pe.edu.tecsup.grifo.auth;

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
import java.util.UUID;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.usuario.Usuario;

/**
 * Una cookie de renovación del navegador (V26, docs/v2/backend.md 4.2). Sirve una sola vez: al usarla
 * se crea otra de la misma familia con el mismo vencimiento. Solo se guarda el hash de su valor.
 */
@Entity
@Table(name = "sesion_renovacion")
public class SesionDeNavegador {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    /** La sesión de terminal del ingreso; null en el panel. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "sesion_terminal_id")
    private SesionTerminal sesionTerminal;

    /** La cadena de cookies de un mismo ingreso. */
    @Column(nullable = false)
    private UUID familia;

    @Column(name = "token_hash", nullable = false, length = 64)
    private String tokenHash;

    @Column(name = "creado_en", nullable = false)
    private OffsetDateTime creadoEn;

    @Column(name = "vence_en", nullable = false)
    private OffsetDateTime venceEn;

    @Column(name = "usado_en")
    private OffsetDateTime usadoEn;

    @Column(name = "revocado_en")
    private OffsetDateTime revocadoEn;

    protected SesionDeNavegador() {
    }

    SesionDeNavegador(Usuario usuario, SesionTerminal sesionTerminal, UUID familia, String tokenHash,
            OffsetDateTime creadoEn, OffsetDateTime venceEn) {
        this.usuario = usuario;
        this.sesionTerminal = sesionTerminal;
        this.familia = familia;
        this.tokenHash = tokenHash;
        this.creadoEn = creadoEn;
        this.venceEn = venceEn;
    }

    /** Ya se usó o se revocó: si vuelve a llegar, alguien la copió. */
    boolean gastada() {
        return usadoEn != null || revocadoEn != null;
    }

    void usar(OffsetDateTime ahora) {
        this.usadoEn = ahora;
    }

    Usuario getUsuario() {
        return usuario;
    }

    SesionTerminal getSesionTerminal() {
        return sesionTerminal;
    }

    UUID getFamilia() {
        return familia;
    }

    OffsetDateTime getVenceEn() {
        return venceEn;
    }
}
