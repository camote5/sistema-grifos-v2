package pe.edu.tecsup.grifo.venta;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import pe.edu.tecsup.grifo.caja.TurnoCaja;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.credito.UnidadCliente;
import pe.edu.tecsup.grifo.terminal.Terminal;

/**
 * Venta hecha en una terminal, dentro de la caja de un operador (docs/v2/backend.md 4.3). Se
 * guarda junto con sus despachos, su detalle, sus pagos y su comprobante en una sola transacción.
 * subtotal es la base gravada; total = subtotal + igv.
 */
@Entity
@Table(name = "venta")
public class Venta {

    public static final String EMITIDA = "EMITIDA";
    public static final String ANULADA = "ANULADA";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private UUID uuid;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "turno_caja_id", nullable = false)
    private TurnoCaja caja;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "terminal_id", nullable = false)
    private Terminal terminal;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cliente_id")
    private Cliente cliente;

    /** La unidad (placa) de una empresa con línea de crédito y su kilometraje al cargar. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "unidad_id")
    private UnidadCliente unidad;

    private Integer kilometraje;

    @Column(name = "fecha_hora", nullable = false)
    private OffsetDateTime fechaHora;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal subtotal;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal igv;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal total;

    @Column(nullable = false, length = 8)
    private String estado = EMITIDA;

    @Column(name = "anulada_en")
    private OffsetDateTime anuladaEn;

    @Column(name = "anulada_por")
    private Integer anuladaPor;

    @Column(name = "motivo_anulacion", length = 200)
    private String motivoAnulacion;

    /** El operador confirmó que era otra venta cuando se parecía a una reciente de su caja. */
    @Column(name = "confirmo_parecida", nullable = false)
    private boolean confirmoParecida;

    @OneToMany(mappedBy = "venta", cascade = CascadeType.ALL)
    @OrderBy("id")
    private List<VentaDetalle> detalles = new ArrayList<>();

    @OneToMany(mappedBy = "venta", cascade = CascadeType.ALL)
    @OrderBy("id")
    private List<PagoVenta> pagos = new ArrayList<>();

    protected Venta() {
    }

    public Venta(UUID uuid, TurnoCaja caja, Terminal terminal, Cliente cliente, OffsetDateTime fechaHora,
            BigDecimal subtotal, BigDecimal igv, BigDecimal total) {
        this.uuid = uuid;
        this.caja = caja;
        this.terminal = terminal;
        this.cliente = cliente;
        this.fechaHora = fechaHora;
        this.subtotal = subtotal;
        this.igv = igv;
        this.total = total;
    }

    public void asignarUnidad(UnidadCliente unidad, Integer kilometraje) {
        this.unidad = unidad;
        this.kilometraje = kilometraje;
    }

    public void confirmarParecida() {
        this.confirmoParecida = true;
    }

    public boolean confirmoParecida() {
        return confirmoParecida;
    }

    public UnidadCliente getUnidad() {
        return unidad;
    }

    public Integer getKilometraje() {
        return kilometraje;
    }

    void agregar(VentaDetalle detalle) {
        detalles.add(detalle);
    }

    void agregar(PagoVenta pago) {
        pagos.add(pago);
    }

    /** La anula una nota de crédito. Los despachos se conservan: el combustible ya salió del tanque. */
    public void anular(Integer usuarioId, String motivo, OffsetDateTime ahora) {
        if (ANULADA.equals(estado)) {
            throw new ReglaDeNegocioException("La venta " + id + " ya está anulada");
        }
        this.estado = ANULADA;
        this.anuladaEn = ahora;
        this.anuladaPor = usuarioId;
        this.motivoAnulacion = motivo;
    }

    /** Lo pagado a crédito: es lo que se devuelve a la línea del cliente si se anula. */
    public BigDecimal montoACredito() {
        return pagos.stream().filter(p -> "CREDITO".equals(p.getMedioPago())).map(PagoVenta::getMonto)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public Long getId() {
        return id;
    }

    public UUID getUuid() {
        return uuid;
    }

    public TurnoCaja getCaja() {
        return caja;
    }

    public Terminal getTerminal() {
        return terminal;
    }

    public Cliente getCliente() {
        return cliente;
    }

    public OffsetDateTime getFechaHora() {
        return fechaHora;
    }

    public BigDecimal getSubtotal() {
        return subtotal;
    }

    public BigDecimal getIgv() {
        return igv;
    }

    public BigDecimal getTotal() {
        return total;
    }

    public String getEstado() {
        return estado;
    }

    public OffsetDateTime getAnuladaEn() {
        return anuladaEn;
    }

    public String getMotivoAnulacion() {
        return motivoAnulacion;
    }

    public List<VentaDetalle> getDetalles() {
        return detalles;
    }

    public List<PagoVenta> getPagos() {
        return pagos;
    }
}
