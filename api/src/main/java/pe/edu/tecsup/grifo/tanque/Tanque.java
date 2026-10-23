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
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import org.hibernate.annotations.Generated;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.producto.Producto;

/**
 * Tanque de combustible. Tabla creada por datos/migraciones (GRIFO-12).
 *
 * Cada tanque guarda un solo producto de combustible. Los niveles mínimo y crítico sirven para
 * alertar cuando el stock baja (telemetría, backlog); la base exige crítico < mínimo < capacidad.
 * Modelo y API: GRIFO-23. Las mangueras toman combustible de un tanque (GRIFO-31).
 */
@Entity
@Table(name = "tanque")
public class Tanque {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "estacion_id", nullable = false)
    private Estacion estacion;

    /** Único dentro de su estación (v2). */
    @Column(nullable = false, length = 20)
    private String codigo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "producto_id", nullable = false)
    private Producto producto;

    @Column(name = "capacidad_gal", nullable = false, precision = 12, scale = 3)
    private BigDecimal capacidadGal;

    @Column(name = "nivel_minimo_gal", nullable = false, precision = 12, scale = 3)
    private BigDecimal nivelMinimoGal;

    @Column(name = "nivel_critico_gal", nullable = false, precision = 12, scale = 3)
    private BigDecimal nivelCriticoGal;

    @Column(nullable = false)
    private boolean activo = true;

    /** Lo pone la base al insertar; marca el plazo para corregir un error de registro (4.11). */
    @Generated
    @Column(name = "creado_en", insertable = false, updatable = false)
    private OffsetDateTime creadoEn;

    protected Tanque() {
    }

    public Tanque(Estacion estacion, String codigo, Producto producto, BigDecimal capacidadGal, BigDecimal nivelMinimoGal,
            BigDecimal nivelCriticoGal) {
        this.estacion = estacion;
        this.codigo = codigo;
        this.producto = producto;
        this.capacidadGal = capacidadGal;
        this.nivelMinimoGal = nivelMinimoGal;
        this.nivelCriticoGal = nivelCriticoGal;
    }

    public void desactivar() {
        this.activo = false;
    }

    /** La capacidad física y el producto no cambian; los niveles de alerta y el estado sí. */
    public void actualizar(BigDecimal nivelMinimoGal, BigDecimal nivelCriticoGal, boolean activo) {
        this.nivelMinimoGal = nivelMinimoGal;
        this.nivelCriticoGal = nivelCriticoGal;
        this.activo = activo;
    }

    public Integer getId() {
        return id;
    }

    public Estacion getEstacion() {
        return estacion;
    }

    public String getCodigo() {
        return codigo;
    }

    public Producto getProducto() {
        return producto;
    }

    public BigDecimal getCapacidadGal() {
        return capacidadGal;
    }

    public BigDecimal getNivelMinimoGal() {
        return nivelMinimoGal;
    }

    public BigDecimal getNivelCriticoGal() {
        return nivelCriticoGal;
    }

    public boolean estaActivo() {
        return activo;
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }

    /** Corrige código, combustible y capacidad de un tanque recién registrado (Correcciones). */
    public void corregir(String codigo, Producto producto, BigDecimal capacidadGal) {
        this.codigo = codigo;
        this.producto = producto;
        this.capacidadGal = capacidadGal;
    }
}
