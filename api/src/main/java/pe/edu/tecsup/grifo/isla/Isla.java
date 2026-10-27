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
import pe.edu.tecsup.grifo.estacion.Estacion;

/** Isla del grifo: agrupa surtidores. Tabla creada por datos/migraciones (GRIFO-12). */
@Entity
@Table(name = "isla")
public class Isla {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Short id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "estacion_id", nullable = false)
    private Estacion estacion;

    /** Único dentro de su estación (v2). */
    @Column(nullable = false, length = 10)
    private String codigo;

    @Column(nullable = false, length = 50)
    private String nombre;

    @Column(nullable = false)
    private boolean activo = true;

    /** Número fijo de la isla en su estación (V14); lo asigna la base con asegurar_islas. */
    @Column(insertable = false, updatable = false)
    private Short numero;

    /** Lo pone la base al insertar; marca el plazo para corregir un error de registro (4.11). */
    @Generated
    @Column(name = "creado_en", insertable = false, updatable = false)
    private OffsetDateTime creadoEn;

    @OneToMany(mappedBy = "isla")
    @OrderBy("codigo")
    private List<Surtidor> surtidores = new ArrayList<>();

    protected Isla() {
    }

    public Isla(Estacion estacion, String codigo, String nombre) {
        this.estacion = estacion;
        this.codigo = codigo;
        this.nombre = nombre;
    }

    /** Agrega el surtidor a la lista en memoria, para que la respuesta lo incluya sin recargar. */
    void agregar(Surtidor surtidor) {
        surtidores.add(surtidor);
    }

    public void actualizar(String nombre, boolean activo) {
        this.nombre = nombre;
        this.activo = activo;
    }

    public Short getId() {
        return id;
    }

    public Estacion getEstacion() {
        return estacion;
    }

    public String getCodigo() {
        return codigo;
    }

    public String getNombre() {
        return nombre;
    }

    public boolean estaActiva() {
        return activo;
    }

    /** La isla en los códigos de surtidor y manguera: su número, o su código sin «I-» (I-PR → PR). */
    public String codigoCorto() {
        return numero != null ? numero.toString() : codigo.replaceFirst("^I-", "");
    }

    public Short getNumero() {
        return numero;
    }

    public List<Surtidor> getSurtidores() {
        return surtidores;
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }

    /** Corrige el código de una isla recién registrada (Correcciones). */
    public void corregir(String codigo) {
        this.codigo = codigo;
    }
}
