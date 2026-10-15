package pe.edu.tecsup.grifo.producto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * Producto que vende el grifo: combustible (por galón) o artículo de tienda (por unidad).
 * Tabla creada por datos/migraciones (GRIFO-12). El precio vive aparte, en PrecioProducto,
 * para conservar el historial.
 */
@Entity
@Table(name = "producto")
public class Producto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 20)
    private String codigo;

    @Column(nullable = false, length = 80)
    private String nombre;

    /** COMBUSTIBLE o TIENDA. */
    @Column(nullable = false, length = 12)
    private String tipo;

    /** GAL o UND. */
    @Column(nullable = false, length = 5)
    private String unidad;

    @Column(nullable = false)
    private boolean activo = true;

    protected Producto() {
    }

    public Producto(String codigo, String nombre, String tipo, String unidad) {
        this.codigo = codigo;
        this.nombre = nombre;
        this.tipo = tipo;
        this.unidad = unidad;
    }

    public void renombrar(String nombre) {
        this.nombre = nombre;
    }

    public void cambiarActivo(boolean activo) {
        this.activo = activo;
    }

    public Integer getId() {
        return id;
    }

    public String getCodigo() {
        return codigo;
    }

    public String getNombre() {
        return nombre;
    }

    public String getTipo() {
        return tipo;
    }

    public String getUnidad() {
        return unidad;
    }

    public boolean estaActivo() {
        return activo;
    }
}
