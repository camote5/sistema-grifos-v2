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
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.venta.Venta;

/**
 * Lo que se le devuelve a una empresa al anular una venta a crédito de un período ya pagado: no hay
 * saldo a favor. El administrador devuelve el dinero por fuera y lo registra.
 */
@Entity
@Table(name = "devolucion_credito")
public class DevolucionCredito {

    public static final String PENDIENTE = "PENDIENTE";
    public static final String REGISTRADA = "REGISTRADA";
    /** Se anuló el pago que la sostenía: la venta anulada volvió a bajar la deuda de su mes. */
    public static final String CANCELADA = "CANCELADA";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cliente_id", nullable = false)
    private Cliente cliente;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "venta_id", nullable = false)
    private Venta venta;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    @Column(nullable = false, length = 10)
    private String estado = PENDIENTE;

    @Column(name = "creada_en", nullable = false)
    private OffsetDateTime creadaEn;

    @Column(name = "medio_pago", length = 15)
    private String medioPago;

    @Column(length = 50)
    private String referencia;

    @Column(name = "devuelta_en")
    private OffsetDateTime devueltaEn;

    @Column(name = "registrada_por")
    private Integer registradaPor;

    protected DevolucionCredito() {
    }

    public DevolucionCredito(Cliente cliente, Venta venta, BigDecimal monto, OffsetDateTime creadaEn) {
        this.cliente = cliente;
        this.venta = venta;
        this.monto = monto;
        this.creadaEn = creadaEn;
    }

    public void registrar(String medioPago, String referencia, Integer por, OffsetDateTime ahora) {
        if (REGISTRADA.equals(estado)) {
            throw new ReglaDeNegocioException("La devolución " + id + " ya está registrada");
        }
        if (CANCELADA.equals(estado)) {
            throw new ReglaDeNegocioException("La devolución " + id + " se canceló al anular su pago");
        }
        this.estado = REGISTRADA;
        this.medioPago = medioPago;
        this.referencia = referencia;
        this.registradaPor = por;
        this.devueltaEn = ahora;
    }

    public void cancelar() {
        if (!PENDIENTE.equals(estado)) {
            throw new IllegalStateException("Solo se cancela una devolución pendiente");
        }
        this.estado = CANCELADA;
    }

    public Integer getId() {
        return id;
    }

    public Cliente getCliente() {
        return cliente;
    }

    public Venta getVenta() {
        return venta;
    }

    public BigDecimal getMonto() {
        return monto;
    }

    public String getEstado() {
        return estado;
    }

    public OffsetDateTime getCreadaEn() {
        return creadaEn;
    }

    public String getMedioPago() {
        return medioPago;
    }

    public String getReferencia() {
        return referencia;
    }

    public OffsetDateTime getDevueltaEn() {
        return devueltaEn;
    }
}
