package pe.edu.tecsup.grifo.credito;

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
import java.util.UUID;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;

/** Una cobranza del administrador a una empresa con línea de crédito. No se edita: se anula con motivo. */
@Entity
@Table(name = "pago_cliente")
public class PagoCliente {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cliente_id", nullable = false)
    private Cliente cliente;

    @Column(name = "fecha_hora", nullable = false)
    private OffsetDateTime fechaHora;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    @Column(name = "medio_pago", nullable = false, length = 15)
    private String medioPago;

    @Column(length = 50)
    private String referencia;

    @Column(length = 200)
    private String observacion;

    @Column(name = "registrado_por", nullable = false)
    private Integer registradoPor;

    @Column(nullable = false)
    private boolean anulado;

    @Column(name = "anulado_motivo", length = 200)
    private String anuladoMotivo;

    @Column(name = "anulado_por")
    private Integer anuladoPor;

    @Column(name = "anulado_en")
    private OffsetDateTime anuladoEn;

    /** El del formulario que lo registró, si lo trajo: un segundo envío igual no crea otro pago. */
    private UUID uuid;

    protected PagoCliente() {
    }

    public PagoCliente(Cliente cliente, OffsetDateTime fechaHora, BigDecimal monto, String medioPago,
            String referencia, String observacion, Integer registradoPor, UUID uuid) {
        this.cliente = cliente;
        this.uuid = uuid;
        this.fechaHora = fechaHora;
        this.monto = monto;
        this.medioPago = medioPago;
        this.referencia = referencia;
        this.observacion = observacion;
        this.registradoPor = registradoPor;
    }

    public void anular(String motivo, Integer por, OffsetDateTime ahora) {
        if (anulado) {
            throw new ReglaDeNegocioException("El pago " + id + " ya está anulado");
        }
        this.anulado = true;
        this.anuladoMotivo = motivo;
        this.anuladoPor = por;
        this.anuladoEn = ahora;
    }

    public Integer getId() {
        return id;
    }

    public Cliente getCliente() {
        return cliente;
    }

    public OffsetDateTime getFechaHora() {
        return fechaHora;
    }

    public BigDecimal getMonto() {
        return monto;
    }

    public String getMedioPago() {
        return medioPago;
    }

    public String getReferencia() {
        return referencia;
    }

    public String getObservacion() {
        return observacion;
    }

    public boolean estaAnulado() {
        return anulado;
    }

    public String getAnuladoMotivo() {
        return anuladoMotivo;
    }
}
