package pe.edu.tecsup.grifo.venta;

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

/** Cómo se pagó la venta. Una venta puede pagarse con varios medios; juntos suman el total. */
@Entity
@Table(name = "pago_venta")
public class PagoVenta {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "venta_id", nullable = false)
    private Venta venta;

    @Column(name = "medio_pago", nullable = false, length = 10)
    private String medioPago;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    @Column(length = 50)
    private String referencia;

    protected PagoVenta() {
    }

    PagoVenta(Venta venta, String medioPago, BigDecimal monto, String referencia) {
        this.venta = venta;
        this.medioPago = medioPago;
        this.monto = monto;
        this.referencia = referencia;
    }

    public String getMedioPago() {
        return medioPago;
    }

    public BigDecimal getMonto() {
        return monto;
    }

    public String getReferencia() {
        return referencia;
    }
}
