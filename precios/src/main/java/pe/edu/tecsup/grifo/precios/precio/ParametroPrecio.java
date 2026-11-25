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
@Table(name = "parametro")
public class ParametroPrecio {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "sede_id")
    private Long sedeId;

    @Column(name = "producto_id")
    private Long productoId;

    @Column(name = "flete")
    private BigDecimal flete;

    @Column(name = "margen")
    private BigDecimal margen;

    @Column(name = "margen_minimo")
    private BigDecimal margenMinimo;

    @Column(name = "redondeo")
    private BigDecimal redondeo;

    @Column(name = "max_cambio")
    private BigDecimal maxCambio;

    @Column(name = "max_cambio_dia")
    private BigDecimal maxCambioDia;

    @Column(name = "max_salto_lista")
    private BigDecimal maxSaltoLista;

    @Column(name = "actualizado_por")
    private Integer actualizadoPor;

    @Column(name = "actualizado_en")
    private OffsetDateTime actualizadoEn;

    protected ParametroPrecio() {
    }

    /** Los valores que el calculador y el revisor necesitan. */
    public pe.edu.tecsup.grifo.precios.calculo.Parametro aParametro() {
        return new pe.edu.tecsup.grifo.precios.calculo.Parametro(flete, margen, margenMinimo, redondeo, maxCambio,
                maxCambioDia, maxSaltoLista);
    }

    public void cambiar(BigDecimal flete, BigDecimal margen, BigDecimal margenMinimo, BigDecimal redondeo,
            BigDecimal maxCambio, BigDecimal maxCambioDia, BigDecimal maxSaltoLista, Integer usuarioId,
            OffsetDateTime ahora) {
        this.flete = flete;
        this.margen = margen;
        this.margenMinimo = margenMinimo;
        this.redondeo = redondeo;
        this.maxCambio = maxCambio;
        this.maxCambioDia = maxCambioDia;
        this.maxSaltoLista = maxSaltoLista;
        this.actualizadoPor = usuarioId;
        this.actualizadoEn = ahora;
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

    public BigDecimal getFlete() {
        return flete;
    }

    public BigDecimal getMargen() {
        return margen;
    }

    public BigDecimal getMargenMinimo() {
        return margenMinimo;
    }

    public BigDecimal getRedondeo() {
        return redondeo;
    }

    public BigDecimal getMaxCambio() {
        return maxCambio;
    }

    public BigDecimal getMaxCambioDia() {
        return maxCambioDia;
    }

    public BigDecimal getMaxSaltoLista() {
        return maxSaltoLista;
    }

    public Integer getActualizadoPor() {
        return actualizadoPor;
    }

    public OffsetDateTime getActualizadoEn() {
        return actualizadoEn;
    }
}
