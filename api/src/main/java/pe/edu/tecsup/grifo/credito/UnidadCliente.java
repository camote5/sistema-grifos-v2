package pe.edu.tecsup.grifo.credito;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.producto.Producto;

/**
 * Una unidad (vehículo) autorizada a cargar con la línea de crédito de su empresa, con sus límites
 * opcionales. Sin combustibles permitidos, carga cualquiera. No se borra: se da de baja.
 */
@Entity
@Table(name = "unidad_cliente")
public class UnidadCliente {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "cliente_id", nullable = false)
    private Cliente cliente;

    @Column(nullable = false, length = 7)
    private String placa;

    @Column(length = 100)
    private String descripcion;

    @Column(nullable = false)
    private boolean activa = true;

    @Column(name = "tope_por_carga", precision = 12, scale = 2)
    private BigDecimal topePorCarga;

    @Column(name = "tope_por_dia", precision = 12, scale = 2)
    private BigDecimal topePorDia;

    @ManyToMany
    @JoinTable(name = "unidad_cliente_producto", joinColumns = @JoinColumn(name = "unidad_id"),
            inverseJoinColumns = @JoinColumn(name = "producto_id"))
    private Set<Producto> productos = new HashSet<>();

    protected UnidadCliente() {
    }

    public UnidadCliente(Cliente cliente, String placa, String descripcion, BigDecimal topePorCarga,
            BigDecimal topePorDia) {
        this.cliente = cliente;
        this.placa = placa;
        this.descripcion = descripcion;
        this.topePorCarga = topePorCarga;
        this.topePorDia = topePorDia;
    }

    public void actualizar(String placa, String descripcion, BigDecimal topePorCarga, BigDecimal topePorDia,
            Set<Producto> productos, boolean activa) {
        this.placa = placa;
        this.descripcion = descripcion;
        this.topePorCarga = topePorCarga;
        this.topePorDia = topePorDia;
        this.productos = new HashSet<>(productos);
        this.activa = activa;
    }

    /** Sin combustibles permitidos, todos lo están. */
    public boolean puedeCargar(Producto producto) {
        return productos.isEmpty() || productos.stream().anyMatch(p -> p.getId().equals(producto.getId()));
    }

    public Integer getId() {
        return id;
    }

    public Cliente getCliente() {
        return cliente;
    }

    public String getPlaca() {
        return placa;
    }

    public String getDescripcion() {
        return descripcion;
    }

    public boolean estaActiva() {
        return activa;
    }

    public BigDecimal getTopePorCarga() {
        return topePorCarga;
    }

    public BigDecimal getTopePorDia() {
        return topePorDia;
    }

    public Set<Producto> getProductos() {
        return productos;
    }
}
