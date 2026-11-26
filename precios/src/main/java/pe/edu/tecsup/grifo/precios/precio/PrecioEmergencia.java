package pe.edu.tecsup.grifo.precios.precio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Un precio manual de emergencia y su auditoría: quién, cuándo, por qué, el precio anterior y cómo terminó. */
@Entity
@Table(name = "precio_emergencia")
public class PrecioEmergencia {

    public static final String VIGENTE = "VIGENTE";
    public static final String REANUDADO = "REANUDADO";
    public static final String LIBERADO = "LIBERADO";
    public static final String REEMPLAZADO = "REEMPLAZADO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sede_id")
    private Long sedeId;

    @Column(name = "producto_id")
    private Long productoId;

    private BigDecimal precio;

    @Column(name = "precio_anterior")
    private BigDecimal precioAnterior;

    private String motivo;

    @Column(name = "creado_por")
    private Integer creadoPor;

    @Column(name = "creado_en")
    private OffsetDateTime creadoEn;

    /** La lista que regía al fijarlo: solo una posterior a ella puede reanudar el modo automático. */
    @Column(name = "lista_base_id")
    private Long listaBaseId;

    @Column(name = "version_publicada")
    private Long versionPublicada;

    private String estado;

    @Column(name = "terminado_en")
    private OffsetDateTime terminadoEn;

    @Column(name = "terminado_por")
    private Integer terminadoPor;

    @Column(name = "terminado_motivo")
    private String terminadoMotivo;

    @Column(name = "version_fin")
    private Long versionFin;

    protected PrecioEmergencia() {
    }

    public PrecioEmergencia(Long sedeId, Long productoId, BigDecimal precio, BigDecimal precioAnterior, String motivo,
            Integer creadoPor, OffsetDateTime creadoEn, Long listaBaseId, Long versionPublicada) {
        this.sedeId = sedeId;
        this.productoId = productoId;
        this.precio = precio;
        this.precioAnterior = precioAnterior;
        this.motivo = motivo;
        this.creadoPor = creadoPor;
        this.creadoEn = creadoEn;
        this.listaBaseId = listaBaseId;
        this.versionPublicada = versionPublicada;
        this.estado = VIGENTE;
    }

    public void terminar(String estado, OffsetDateTime cuando, Integer usuarioId, String motivo, Long versionFin) {
        this.estado = estado;
        this.terminadoEn = cuando;
        this.terminadoPor = usuarioId;
        this.terminadoMotivo = motivo;
        this.versionFin = versionFin;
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

    public BigDecimal getPrecioAnterior() {
        return precioAnterior;
    }

    public String getMotivo() {
        return motivo;
    }

    public Integer getCreadoPor() {
        return creadoPor;
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }

    public Long getListaBaseId() {
        return listaBaseId;
    }

    public String getEstado() {
        return estado;
    }
}
