package pe.edu.tecsup.grifo.despacho;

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
import pe.edu.tecsup.grifo.isla.Manguera;
import pe.edu.tecsup.grifo.tanque.Tanque;
import pe.edu.tecsup.grifo.trabajador.Trabajador;

/**
 * Despacho de combustible en una manguera (GRIFO-38). Tabla creada por datos/migraciones.
 *
 * uuidDispositivo lo genera la app al registrar el despacho, incluso sin señal; es único en la
 * base, así que reenviar el mismo despacho al sincronizar no lo duplica (GRIFO-40). fechaHora es
 * cuando ocurrió en la isla y sincronizadoEn, cuando llegó a la API.
 */
@Entity
@Table(name = "despacho")
public class Despacho {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "uuid_dispositivo", nullable = false, unique = true)
    private UUID uuidDispositivo;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "manguera_id", nullable = false)
    private Manguera manguera;

    /** Tanque del que salió: el de la manguera al venderse. Reasignarla después no lo cambia. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tanque_id", nullable = false, updatable = false)
    private Tanque tanque;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "trabajador_id", nullable = false)
    private Trabajador trabajador;

    @Column(name = "fecha_hora", nullable = false)
    private OffsetDateTime fechaHora;

    @Column(nullable = false, precision = 12, scale = 3)
    private BigDecimal galones;

    @Column(name = "precio_unitario", nullable = false, precision = 10, scale = 2)
    private BigDecimal precioUnitario;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal monto;

    @Column(name = "sincronizado_en", nullable = false)
    private OffsetDateTime sincronizadoEn;

    protected Despacho() {
    }

    public Despacho(UUID uuidDispositivo, Manguera manguera, Trabajador trabajador, OffsetDateTime fechaHora,
            BigDecimal galones, BigDecimal precioUnitario, BigDecimal monto, OffsetDateTime sincronizadoEn) {
        this.uuidDispositivo = uuidDispositivo;
        this.manguera = manguera;
        this.tanque = manguera.getTanque();
        this.trabajador = trabajador;
        this.fechaHora = fechaHora;
        this.galones = galones;
        this.precioUnitario = precioUnitario;
        this.monto = monto;
        this.sincronizadoEn = sincronizadoEn;
    }

    public Tanque getTanque() {
        return tanque;
    }

    public Long getId() {
        return id;
    }

    public UUID getUuidDispositivo() {
        return uuidDispositivo;
    }

    public Manguera getManguera() {
        return manguera;
    }

    public Trabajador getTrabajador() {
        return trabajador;
    }

    public OffsetDateTime getFechaHora() {
        return fechaHora;
    }

    public BigDecimal getGalones() {
        return galones;
    }

    public BigDecimal getPrecioUnitario() {
        return precioUnitario;
    }

    public BigDecimal getMonto() {
        return monto;
    }

    public OffsetDateTime getSincronizadoEn() {
        return sincronizadoEn;
    }
}
