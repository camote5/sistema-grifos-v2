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
import pe.edu.tecsup.grifo.tanque.Ramal;
import pe.edu.tecsup.grifo.tanque.Tanque;

/**
 * Manguera de un surtidor: posición fija M-<número>-<isla>, con el número dentro del bloque de su
 * surtidor. Toma combustible de un ramal y, por él, de un tanque; por eso despacha el producto de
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

    /** Copia del tanque de su ramal (la mantiene la base): lo que vende hoy la manguera. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tanque_id", nullable = false)
    private Tanque tanque;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "ramal_id", nullable = false)
    private Ramal ramal;

    /** Número de la manguera en su isla, dentro del bloque de su surtidor (S2 → 7 a 12). */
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

    public Manguera(Surtidor surtidor, Ramal ramal, Short numero) {
        this.surtidor = surtidor;
        this.numero = numero;
        conectar(ramal);
    }

    /** Conecta la manguera a un ramal: desde ahora vende del tanque de ese ramal. */
    public void conectar(Ramal ramal) {
        this.ramal = ramal;
        this.tanque = ramal.getTanque();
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

    public Ramal getRamal() {
        return ramal;
    }

    /** M-8-6: manguera 8 de la isla 6. */
    public String getCodigo() {
        return "M-" + numero + "-" + surtidor.getIsla().codigoCorto();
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
