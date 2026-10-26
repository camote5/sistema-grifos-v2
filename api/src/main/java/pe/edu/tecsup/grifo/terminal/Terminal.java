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
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.isla.Isla;

/**
 * Equipo registrado de una estación (v2). Con isla es una terminal de playa; sin isla, de oficina.
 *
 * Se activa una sola vez: el administrador genera un código de activación, lo escribe en el
 * navegador del equipo y la API entrega la credencial que el equipo guarda. De ambos solo se
 * guarda el hash.
 */
@Entity
@Table(name = "terminal")
public class Terminal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "estacion_id", nullable = false)
    private Estacion estacion;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "isla_id")
    private Isla isla;

    @Column(nullable = false, length = 10)
    private String codigo;

    @Column(nullable = false, length = 50)
    private String nombre;

    @Column(name = "credencial_hash", length = 64)
    private String credencialHash;

    @Column(name = "activacion_hash", length = 64)
    private String activacionHash;

    @Column(name = "activacion_vence")
    private OffsetDateTime activacionVence;

    @Column(name = "activada_en")
    private OffsetDateTime activadaEn;

    @Column(nullable = false)
    private boolean activo = true;

    /** Número fijo de la terminal en su estación (V14): la isla n tiene la 2n−1 y la 2n. */
    @Column(insertable = false, updatable = false)
    private Short numero;

    protected Terminal() {
    }

    public Terminal(Estacion estacion, Isla isla, String codigo, String nombre) {
        this.estacion = estacion;
        this.isla = isla;
        this.codigo = codigo;
        this.nombre = nombre;
    }

    public void actualizar(String nombre, Isla isla, boolean activo) {
        this.nombre = nombre;
        this.isla = isla;
        this.activo = activo;
    }

    /** Un código nuevo reemplaza al anterior y deja sin efecto la credencial del equipo actual. */
    void prepararActivacion(String codigoHash, OffsetDateTime vence) {
        this.activacionHash = codigoHash;
        this.activacionVence = vence;
        this.credencialHash = null;
        this.activadaEn = null;
    }

    void activar(String credencialHash, OffsetDateTime ahora) {
        this.credencialHash = credencialHash;
        this.activadaEn = ahora;
        this.activacionHash = null;
        this.activacionVence = null;
    }

    public boolean activacionVencida(OffsetDateTime ahora) {
        return activacionVence == null || ahora.isAfter(activacionVence);
    }

    public Integer getId() {
        return id;
    }

    public Estacion getEstacion() {
        return estacion;
    }

    public Isla getIsla() {
        return isla;
    }

    public String getCodigo() {
        return codigo;
    }

    public String getNombre() {
        return nombre;
    }

    public boolean estaActivada() {
        return credencialHash != null;
    }

    public OffsetDateTime getActivadaEn() {
        return activadaEn;
    }

    public boolean estaActiva() {
        return activo;
    }

    public Short getNumero() {
        return numero;
    }
}
