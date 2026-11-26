package pe.edu.tecsup.grifo.producto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Generated;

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

    /** Letra de los códigos de ramal de un combustible (P-R-1); null en productos de tienda. */
    @Column(name = "letra_ramal", length = 1)
    private String letraRamal;

    /** Clave del catálogo oficial de combustibles (V30); null en tienda y en combustibles sin enlazar. */
    @Column(name = "combustible_clave", length = 30)
    private String combustibleClave;

    /** Lo pone la base al insertar; marca el plazo para corregir un error de registro (4.11). */
    @Generated
    @Column(name = "creado_en", insertable = false, updatable = false)
    private OffsetDateTime creadoEn;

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

    public String getLetraRamal() {
        return letraRamal;
    }

    public void asignarLetraRamal(String letraRamal) {
        this.letraRamal = letraRamal;
    }

    public String getCombustibleClave() {
        return combustibleClave;
    }

    /** Enlaza el producto al catálogo: guarda la clave y toma el nombre oficial; código y letra no cambian. */
    public void enlazarCombustible(Combustible combustible) {
        this.combustibleClave = combustible.getClave();
        this.nombre = combustible.getNombre();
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

    /** Símbolo para mostrar la unidad: gal, L, m³ o und. */
    public static String simbolo(String unidad) {
        return switch (unidad) {
            case "L" -> "L";
            case "M3" -> "m³";
            case "UND" -> "und";
            default -> "gal";
        };
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }

    /** Corrige código y unidad de un producto recién registrado (Correcciones). */
    public void corregir(String codigo, String unidad) {
        this.codigo = codigo;
        this.unidad = unidad;
    }
}
