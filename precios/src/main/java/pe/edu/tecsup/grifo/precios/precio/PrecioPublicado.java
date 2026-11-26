package pe.edu.tecsup.grifo.precios.precio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

@Entity
@Table(name = "precio_publicado")
public class PrecioPublicado {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sede_id")
    private Long sedeId;

    @Column(name = "producto_id")
    private Long productoId;

    @Column(name = "precio")
    private BigDecimal precio;

    @Column(name = "version")
    private long version;

    @Column(name = "vigente_desde")
    private OffsetDateTime vigenteDesde;

    @Column(name = "origen")
    private String origen;

    @Column(name = "calculo_id")
    private Long calculoId;

    @Column(name = "publicado_por")
    private Integer publicadoPor;

    @Column(name = "motivo")
    private String motivo;

    @Column(name = "creado_en")
    private OffsetDateTime creadoEn;

    protected PrecioPublicado() {
    }

    public PrecioPublicado(Long sedeId, Long productoId, BigDecimal precio, long version, OffsetDateTime vigenteDesde,
            String origen, Long calculoId, Integer publicadoPor, String motivo, OffsetDateTime creadoEn) {
        this.sedeId = sedeId;
        this.productoId = productoId;
        this.precio = precio;
        this.version = version;
        this.vigenteDesde = vigenteDesde;
        this.origen = origen;
        this.calculoId = calculoId;
        this.publicadoPor = publicadoPor;
        this.motivo = motivo;
        this.creadoEn = creadoEn;
    }

    public Long getId() {
        return id;
    }

    public Long getSedeId() {
        return sedeId;
    }

    public Long getProductoId() {
        return productoId;
    }

    public BigDecimal getPrecio() {
        return precio;
    }

    public long getVersion() {
        return version;
    }

    public OffsetDateTime getVigenteDesde() {
        return vigenteDesde;
    }

    public String getOrigen() {
        return origen;
    }

    public Long getCalculoId() {
        return calculoId;
    }

    public Integer getPublicadoPor() {
        return publicadoPor;
    }

    public String getMotivo() {
        return motivo;
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }
}
