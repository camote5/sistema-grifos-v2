package pe.edu.tecsup.grifo.producto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

/**
 * Combustible del catálogo oficial (datos/migraciones V30). Es de solo lectura:
 * el catálogo cambia solo con una migración.
 */
@Entity
@Immutable
@Table(name = "combustible")
public class Combustible {

    @Id
    @Column(length = 30)
    private String clave;

    @Column(nullable = false, length = 10)
    private String codigo;

    @Column(nullable = false, length = 60)
    private String nombre;

    @Column(name = "nombre_corto", nullable = false, length = 20)
    private String nombreCorto;

    /** GAL o M3. */
    @Column(nullable = false, length = 3)
    private String unidad;

    @Column(name = "letra_ramal", nullable = false, length = 1)
    private String letraRamal;

    @Column(nullable = false)
    private short orden;

    protected Combustible() {
    }

    public String getClave() {
        return clave;
    }

    public String getCodigo() {
        return codigo;
    }

    public String getNombre() {
        return nombre;
    }

    public String getNombreCorto() {
        return nombreCorto;
    }

    public String getUnidad() {
        return unidad;
    }

    public String getLetraRamal() {
        return letraRamal;
    }

    public short getOrden() {
        return orden;
    }
}
