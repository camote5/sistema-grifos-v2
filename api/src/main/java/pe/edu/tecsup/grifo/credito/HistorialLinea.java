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

/** Un cambio de estado o de límite de una línea de crédito. por = null: lo hizo el sistema. */
@Entity
@Table(name = "historial_linea_credito")
public class HistorialLinea {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cliente_id", nullable = false)
    private Cliente cliente;

    @Column(name = "estado_anterior", length = 13)
    private String estadoAnterior;

    @Column(name = "estado_nuevo", length = 13)
    private String estadoNuevo;

    @Column(name = "limite_anterior", precision = 12, scale = 2)
    private BigDecimal limiteAnterior;

    @Column(name = "limite_nuevo", precision = 12, scale = 2)
    private BigDecimal limiteNuevo;

    @Column(nullable = false, length = 200)
    private String motivo;

    private Integer por;

    @Column(nullable = false)
    private OffsetDateTime en;

    protected HistorialLinea() {
    }

    public HistorialLinea(Cliente cliente, String estadoAnterior, String estadoNuevo, BigDecimal limiteAnterior,
            BigDecimal limiteNuevo, String motivo, Integer por, OffsetDateTime en) {
        this.cliente = cliente;
        this.estadoAnterior = estadoAnterior;
        this.estadoNuevo = estadoNuevo;
        this.limiteAnterior = limiteAnterior;
        this.limiteNuevo = limiteNuevo;
        this.motivo = motivo;
        this.por = por;
        this.en = en;
    }

    public Integer getId() {
        return id;
    }

    public String getEstadoAnterior() {
        return estadoAnterior;
    }

    public String getEstadoNuevo() {
        return estadoNuevo;
    }

    public BigDecimal getLimiteAnterior() {
        return limiteAnterior;
    }

    public BigDecimal getLimiteNuevo() {
        return limiteNuevo;
    }

    public String getMotivo() {
        return motivo;
    }

    public Integer getPor() {
        return por;
    }

    public OffsetDateTime getEn() {
        return en;
    }
}
