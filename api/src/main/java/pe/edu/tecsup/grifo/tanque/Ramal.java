package pe.edu.tecsup.grifo.tanque;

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
import org.hibernate.annotations.Generated;

/**
 * Salida física de un tanque que alimenta a lo sumo una manguera activa (docs/v2/backend.md 4.13).
 * Código fijo: letra del combustible + R + número correlativo por combustible en la estación (P-R-4).
 * Un ramal retirado queda inactivo y su número no se reutiliza.
 */
@Entity
@Table(name = "ramal")
public class Ramal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(name = "estacion_id", nullable = false)
    private Short estacionId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tanque_id", nullable = false)
    private Tanque tanque;

    @Column(nullable = false)
    private Short numero;

    @Column(nullable = false, length = 10)
    private String codigo;

    @Column(nullable = false)
    private boolean activo = true;

    @Generated
    @Column(name = "creado_en", insertable = false, updatable = false)
    private OffsetDateTime creadoEn;

    protected Ramal() {
    }

    public Ramal(Tanque tanque, short numero, String codigo) {
        this.estacionId = tanque.getEstacion().getId();
        this.tanque = tanque;
        this.numero = numero;
        this.codigo = codigo;
    }

    public void retirar() {
        this.activo = false;
    }

    public Integer getId() {
        return id;
    }

    public Short getEstacionId() {
        return estacionId;
    }

    public Tanque getTanque() {
        return tanque;
    }

    public Short getNumero() {
        return numero;
    }

    public String getCodigo() {
        return codigo;
    }

    public boolean estaActivo() {
        return activo;
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }
}
