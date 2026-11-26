package pe.edu.tecsup.grifo.central.sede;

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

/** Algo que el dueño le manda hacer a una sede. La celda la recoge en su latido, la ejecuta y confirma. */
@Entity
@Table(name = "orden")
public class Orden {

    public static final String BLOQUEAR = "BLOQUEAR";
    public static final String DESBLOQUEAR = "DESBLOQUEAR";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sede_id")
    private Sede sede;

    @Column(nullable = false, length = 12)
    private String tipo;

    @Column(length = 200)
    private String motivo;

    @Column(name = "creada_en", nullable = false)
    private OffsetDateTime creadaEn;

    @Column(name = "creada_por", nullable = false, length = 50)
    private String creadaPor;

    @Column(name = "entregada_en")
    private OffsetDateTime entregadaEn;

    @Column(name = "confirmada_en")
    private OffsetDateTime confirmadaEn;

    @Column(length = 200)
    private String resultado;

    protected Orden() {
    }

    public Orden(Sede sede, String tipo, String motivo, String creadaPor, OffsetDateTime ahora) {
        this.sede = sede;
        this.tipo = tipo;
        this.motivo = motivo;
        this.creadaPor = creadaPor;
        this.creadaEn = ahora;
    }

    public void entregada(OffsetDateTime ahora) {
        if (entregadaEn == null) {
            entregadaEn = ahora;
        }
    }

    public void confirmada(OffsetDateTime ahora, String resultado) {
        if (confirmadaEn == null) {
            confirmadaEn = ahora;
            this.resultado = resultado;
            entregada(ahora);
        }
    }

    public Long getId() {
        return id;
    }

    public String getTipo() {
        return tipo;
    }

    public String getMotivo() {
        return motivo;
    }

    public OffsetDateTime getCreadaEn() {
        return creadaEn;
    }

    public String getCreadaPor() {
        return creadaPor;
    }

    public OffsetDateTime getEntregadaEn() {
        return entregadaEn;
    }

    public OffsetDateTime getConfirmadaEn() {
        return confirmadaEn;
    }

    public String getResultado() {
        return resultado;
    }
}
