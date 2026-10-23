package pe.edu.tecsup.grifo.isla;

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
import pe.edu.tecsup.grifo.tanque.Tanque;

/**
 * Manguera de un surtidor. Toma combustible de un tanque, y por eso despacha el producto de
 * ese tanque. Cada manguera tiene su propio contómetro (lecturas en GRIFO-32).
 */
@Entity
@Table(name = "manguera")
public class Manguera {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "surtidor_id", nullable = false)
    private Surtidor surtidor;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tanque_id", nullable = false)
    private Tanque tanque;

    /** Número de la manguera dentro de su surtidor: 1, 2, 3… */
    @Column(nullable = false)
    private Short numero;

    @Column(nullable = false)
    private boolean activo = true;

    /** Lo pone la base al insertar; marca el plazo para corregir un error de registro (4.11). */
    @Generated
    @Column(name = "creado_en", insertable = false, updatable = false)
    private OffsetDateTime creadoEn;

    protected Manguera() {
    }

    public Manguera(Surtidor surtidor, Tanque tanque, Short numero) {
        this.surtidor = surtidor;
        this.tanque = tanque;
        this.numero = numero;
    }

    public void actualizar(Tanque tanque, boolean activo) {
        this.tanque = tanque;
        this.activo = activo;
    }

    public Integer getId() {
        return id;
    }

    public Surtidor getSurtidor() {
        return surtidor;
    }

    public Tanque getTanque() {
        return tanque;
    }

    public Short getNumero() {
        return numero;
    }

    public boolean estaActiva() {
        return activo;
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }

    /** Corrige el número de una manguera recién registrada (Correcciones). */
    public void corregir(Short numero) {
        this.numero = numero;
    }
}
