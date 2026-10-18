package pe.edu.tecsup.grifo.recepcion;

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
import pe.edu.tecsup.grifo.tanque.Tanque;

/**
 * Descarga de una cisterna en un tanque (GRIFO-25). Tabla creada por datos/migraciones.
 *
 * Es la entrada de combustible al grifo: el stock de un tanque es la suma de sus recepciones
 * menos los despachos de sus mangueras (GRIFO-26). La orden de compra es opcional y la gestiona
 * el módulo de compras (backlog); aquí solo se lee.
 */
@Entity
@Table(name = "recepcion_cisterna")
public class RecepcionCisterna {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tanque_id", nullable = false)
    private Tanque tanque;

    @Column(name = "orden_compra_id", insertable = false, updatable = false)
    private Integer ordenCompraId;

    @Column(name = "guia_remision", nullable = false, length = 30)
    private String guiaRemision;

    @Column(name = "volumen_gal", nullable = false, precision = 12, scale = 3)
    private BigDecimal volumenGal;

    @Column(name = "fecha_hora", nullable = false)
    private OffsetDateTime fechaHora;

    @Column(name = "registrado_por", nullable = false)
    private Integer registradoPor;

    protected RecepcionCisterna() {
    }

    public RecepcionCisterna(Tanque tanque, String guiaRemision, BigDecimal volumenGal, OffsetDateTime fechaHora,
            Integer registradoPor) {
        this.tanque = tanque;
        this.guiaRemision = guiaRemision;
        this.volumenGal = volumenGal;
        this.fechaHora = fechaHora;
        this.registradoPor = registradoPor;
    }

    public Integer getId() {
        return id;
    }

    public Tanque getTanque() {
        return tanque;
    }

    public Integer getOrdenCompraId() {
        return ordenCompraId;
    }

    public String getGuiaRemision() {
        return guiaRemision;
    }

    public BigDecimal getVolumenGal() {
        return volumenGal;
    }

    public OffsetDateTime getFechaHora() {
        return fechaHora;
    }

    public Integer getRegistradoPor() {
        return registradoPor;
    }
}
