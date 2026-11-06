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
import java.time.LocalDate;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.venta.Venta;

/**
 * Un asiento del libro de crédito de una empresa, en su período (día 1 del mes). La deuda de un
 * período es SALDO_INICIAL + CONSUMO − ANULACION − PAGO + ANULACION_PAGO. No se edita ni se borra.
 */
@Entity
@Table(name = "movimiento_credito")
public class MovimientoCredito {

    public static final String SALDO_INICIAL = "SALDO_INICIAL";
    public static final String CONSUMO = "CONSUMO";
    public static final String ANULACION = "ANULACION";
    public static final String PAGO = "PAGO";
    public static final String ANULACION_PAGO = "ANULACION_PAGO";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cliente_id", nullable = false)
    private Cliente cliente;

    @Column(nullable = false)
    private LocalDate periodo;

    @Column(nullable = false, length = 15)
    private String tipo;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "venta_id")
    private Venta venta;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "pago_id")
    private PagoCliente pago;

    @Column(nullable = false)
    private OffsetDateTime fecha;

    @Column(name = "registrado_por")
    private Integer registradoPor;

    protected MovimientoCredito() {
    }

    public MovimientoCredito(Cliente cliente, LocalDate periodo, String tipo, BigDecimal monto, Venta venta,
            PagoCliente pago, OffsetDateTime fecha, Integer registradoPor) {
        this.cliente = cliente;
        this.periodo = periodo;
        this.tipo = tipo;
        this.monto = monto;
        this.venta = venta;
        this.pago = pago;
        this.fecha = fecha;
        this.registradoPor = registradoPor;
    }

    public Long getId() {
        return id;
    }

    public Cliente getCliente() {
        return cliente;
    }

    public LocalDate getPeriodo() {
        return periodo;
    }

    public String getTipo() {
        return tipo;
    }

    public BigDecimal getMonto() {
        return monto;
    }

    public Venta getVenta() {
        return venta;
    }

    public PagoCliente getPago() {
        return pago;
    }

    public OffsetDateTime getFecha() {
        return fecha;
    }
}
