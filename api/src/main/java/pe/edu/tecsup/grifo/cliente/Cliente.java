package pe.edu.tecsup.grifo.cliente;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;

/**
 * Cliente empresa con línea de crédito. saldoPendiente es lo que debe: la API lo actualiza en la
 * misma transacción que la venta a crédito o la anulación (docs/arquitectura.md, decisión 7).
 */
@Entity
@Table(name = "cliente")
public class Cliente {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false, unique = true, length = 11)
    private String ruc;

    @Column(name = "razon_social", nullable = false, length = 150)
    private String razonSocial;

    @Column(length = 200)
    private String direccion;

    @Column(length = 15)
    private String telefono;

    @Column(length = 120)
    private String email;

    @Column(name = "limite_credito", nullable = false, precision = 12, scale = 2)
    private BigDecimal limiteCredito;

    @Column(name = "saldo_pendiente", nullable = false, precision = 12, scale = 2)
    private BigDecimal saldoPendiente = BigDecimal.ZERO;

    @Column(nullable = false)
    private boolean activo = true;

    protected Cliente() {
    }

    public Cliente(String ruc, String razonSocial, String direccion, String telefono, String email,
            BigDecimal limiteCredito) {
        this.ruc = ruc;
        actualizar(razonSocial, direccion, telefono, email, limiteCredito, true);
    }

    public final void actualizar(String razonSocial, String direccion, String telefono, String email,
            BigDecimal limiteCredito, boolean activo) {
        if (saldoPendiente != null && limiteCredito.compareTo(saldoPendiente) < 0) {
            throw new ReglaDeNegocioException("El límite de crédito no puede ser menor que la deuda actual (S/ "
                    + saldoPendiente.toPlainString() + ")");
        }
        this.razonSocial = razonSocial;
        this.direccion = direccion;
        this.telefono = telefono;
        this.email = email;
        this.limiteCredito = limiteCredito;
        this.activo = activo;
    }

    public BigDecimal disponible() {
        return limiteCredito.subtract(saldoPendiente);
    }

    /** Suma una venta a crédito a la deuda; falla si supera el límite. */
    public void cargar(BigDecimal monto) {
        if (!activo) {
            throw new ReglaDeNegocioException("El cliente " + razonSocial + " está inactivo");
        }
        if (monto.compareTo(disponible()) > 0) {
            throw new ReglaDeNegocioException("El crédito disponible de " + razonSocial + " es S/ "
                    + disponible().toPlainString() + "; la venta a crédito es de S/ " + monto.toPlainString());
        }
        saldoPendiente = saldoPendiente.add(monto);
    }

    /** Devuelve a la línea de crédito el monto de una venta anulada. */
    public void abonar(BigDecimal monto) {
        saldoPendiente = saldoPendiente.subtract(monto).max(BigDecimal.ZERO);
    }

    public Integer getId() {
        return id;
    }

    public String getRuc() {
        return ruc;
    }

    public String getRazonSocial() {
        return razonSocial;
    }

    public String getDireccion() {
        return direccion;
    }

    public String getTelefono() {
        return telefono;
    }

    public String getEmail() {
        return email;
    }

    public BigDecimal getLimiteCredito() {
        return limiteCredito;
    }

    public BigDecimal getSaldoPendiente() {
        return saldoPendiente;
    }

    public boolean estaActivo() {
        return activo;
    }
}
