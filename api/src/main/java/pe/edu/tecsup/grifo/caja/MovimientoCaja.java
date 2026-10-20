package pe.edu.tecsup.grifo.caja;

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

/** Entrada o salida de efectivo que no es una venta (por ejemplo, un pago menor). Entra en el cuadre. */
@Entity
@Table(name = "movimiento_caja")
public class MovimientoCaja {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "turno_caja_id", nullable = false)
    private TurnoCaja caja;

    @Column(nullable = false, length = 7)
    private String tipo;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    @Column(nullable = false, length = 150)
    private String motivo;

    @Column(name = "fecha_hora", nullable = false)
    private OffsetDateTime fechaHora;

    @Column(name = "registrado_por", nullable = false)
    private Integer registradoPor;

    protected MovimientoCaja() {
    }

    public MovimientoCaja(TurnoCaja caja, String tipo, BigDecimal monto, String motivo, OffsetDateTime fechaHora,
            Integer registradoPor) {
        this.caja = caja;
        this.tipo = tipo;
        this.monto = monto;
        this.motivo = motivo;
        this.fechaHora = fechaHora;
        this.registradoPor = registradoPor;
    }

    public Integer getId() {
        return id;
    }

    public String getTipo() {
        return tipo;
    }

    public BigDecimal getMonto() {
        return monto;
    }

    public String getMotivo() {
        return motivo;
    }

    public OffsetDateTime getFechaHora() {
        return fechaHora;
    }
}
