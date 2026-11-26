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
@Table(name = "calculo")
public class Calculo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sede_id")
    private Long sedeId;

    @Column(name = "producto_id")
    private Long productoId;

    @Column(name = "lista_id")
    private Long listaId;

    @Column(name = "costo")
    private BigDecimal costo;

    @Column(name = "precio")
    private BigDecimal precio;

    @Column(name = "resultado")
    private String resultado;

    @Column(name = "motivo")
    private String motivo;

    @Column(name = "vigente_desde")
    private OffsetDateTime vigenteDesde;

    @Column(name = "creado_en")
    private OffsetDateTime creadoEn;

    @Column(name = "recalculo")
    private boolean recalculo;

    protected Calculo() {
    }

    public static final String PENDIENTE = "PENDIENTE";
    public static final String RETENIDO = "RETENIDO";
    public static final String FORZADO = "FORZADO";
    public static final String PUBLICADO = "PUBLICADO";

    public Calculo(Long sedeId, Long productoId, Long listaId, OffsetDateTime creadoEn) {
        this.sedeId = sedeId;
        this.productoId = productoId;
        this.listaId = listaId;
        this.creadoEn = creadoEn;
    }

    /** Un cálculo nuevo que reemplaza a uno ya publicado o forzado (cambio de parámetro, de planta). */
    public static Calculo recalculo(Long sedeId, Long productoId, Long listaId, OffsetDateTime creadoEn) {
        Calculo c = new Calculo(sedeId, productoId, listaId, creadoEn);
        c.recalculo = true;
        return c;
    }

    public boolean isRecalculo() {
        return recalculo;
    }

    /** Pone el resultado de un cálculo (o de un recálculo del mismo cálculo). */
    public void resultado(BigDecimal costo, BigDecimal precio, String resultado, String motivo,
            OffsetDateTime vigenteDesde) {
        this.costo = costo;
        this.precio = precio;
        this.resultado = resultado;
        this.motivo = motivo;
        this.vigenteDesde = vigenteDesde;
    }

    public void marcar(String resultado) {
        this.resultado = resultado;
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

    public Long getListaId() {
        return listaId;
    }

    public BigDecimal getCosto() {
        return costo;
    }

    public BigDecimal getPrecio() {
        return precio;
    }

    public String getResultado() {
        return resultado;
    }

    public String getMotivo() {
        return motivo;
    }

    public OffsetDateTime getVigenteDesde() {
        return vigenteDesde;
    }

    public OffsetDateTime getCreadoEn() {
        return creadoEn;
    }
}
