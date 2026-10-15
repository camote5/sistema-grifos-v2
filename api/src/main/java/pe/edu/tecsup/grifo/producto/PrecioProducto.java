package pe.edu.tecsup.grifo.producto;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Un precio de un producto y el periodo en que rigió. El vigente es el que no tiene
 * vigente_hasta; la base garantiza que haya uno solo por producto (índice ux_precio_vigente).
 */
@Entity
@Table(name = "precio_producto")
public class PrecioProducto {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "producto_id", nullable = false)
    private Producto producto;

    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal precio;

    @Column(name = "vigente_desde", nullable = false)
    private OffsetDateTime vigenteDesde;

    @Column(name = "vigente_hasta")
    private OffsetDateTime vigenteHasta;

    /** Id del usuario que registró el precio. */
    @Column(name = "registrado_por", nullable = false)
    private Integer registradoPor;

    protected PrecioProducto() {
    }

    public PrecioProducto(Producto producto, BigDecimal precio, OffsetDateTime desde, Integer registradoPor) {
        this.producto = producto;
        this.precio = precio;
        this.vigenteDesde = desde;
        this.registradoPor = registradoPor;
    }

    /** Deja de regir desde el momento indicado. */
    public void cerrar(OffsetDateTime hasta) {
        this.vigenteHasta = hasta;
    }

    public Integer getId() {
        return id;
    }

    public Producto getProducto() {
        return producto;
    }

    public BigDecimal getPrecio() {
        return precio;
    }

    public OffsetDateTime getVigenteDesde() {
        return vigenteDesde;
    }

    public OffsetDateTime getVigenteHasta() {
        return vigenteHasta;
    }

    public Integer getRegistradoPor() {
        return registradoPor;
    }
}
