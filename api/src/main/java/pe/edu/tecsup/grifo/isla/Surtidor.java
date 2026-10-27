package pe.edu.tecsup.grifo.isla;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.Generated;

/**
 * Surtidor de una isla: una posición fija S<n>-I<isla> con hasta 6 mangueras, que reserva los números
 * 6(n−1)+1 a 6n de la isla (docs/v2/backend.md 4.13). Si se cambia el equipo, el nuevo adopta la posición.
 */
@Entity
@Table(name = "surtidor")
public class Surtidor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "isla_id", nullable = false)
    private Isla isla;

    @Column(nullable = false, length = 20)
    private String codigo;

    /** Número del surtidor en su isla: 1, 2… */
    @Column(nullable = false)
    private Short numero;

    @Column(nullable = false)
    private boolean activo = true;

    /** Lo pone la base al insertar; marca el plazo para corregir un error de registro (4.11). */
    @Generated
    @Column(name = "creado_en", insertable = false, updatable = false)
    private OffsetDateTime creadoEn;

    @OneToMany(mappedBy = "surtidor")
    @OrderBy("numero")
    private List<Manguera> mangueras = new ArrayList<>();

    protected Surtidor() {
    }

    public Surtidor(Isla isla, short numero) {
        this.isla = isla;
        this.numero = numero;
        this.codigo = "S" + numero + "-I" + isla.codigoCorto();
    }

    /** Primer número de manguera del bloque de este surtidor en la isla. */
    public short primerNumeroDeManguera() {
        return (short) (6 * (numero - 1) + 1);
    }

    /** Agrega la manguera a la lista en memoria, para que la respuesta la incluya sin recargar. */
    void agregar(Manguera manguera) {
        mangueras.add(manguera);
    }

    public void cambiarActivo(boolean activo) {
        this.activo = activo;
    }

    public Integer getId() {
        return id;
    }

    public Isla getIsla() {
        return isla;
    }

    public String getCodigo() {
        return codigo;
    }

    public Short getNumero() {
        return numero;
    }

    public boolean estaActivo() {
        return activo;
    }

    public List<Manguera> getMangueras() {
        return mangueras;
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }

    /** Corrige el código de un surtidor recién registrado (Correcciones). */
    public void corregir(String codigo) {
        this.codigo = codigo;
    }
}
