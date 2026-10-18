package pe.edu.tecsup.grifo.inventario;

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
import pe.edu.tecsup.grifo.tanque.Tanque;

/**
 * Medición física del combustible de un tanque (GRIFO-27). Tabla creada por datos/migraciones.
 *
 * Es el inventario real con el que se compara el teórico para obtener la merma. Desde la API
 * solo se registran mediciones MANUAL (varillaje); TELEMETRIA queda para los sensores (backlog).
 */
@Entity
@Table(name = "medicion_tanque")
public class MedicionTanque {

    public static final String MANUAL = "MANUAL";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "tanque_id", nullable = false)
    private Tanque tanque;

    @Column(name = "fecha_hora", nullable = false)
    private OffsetDateTime fechaHora;

    @Column(name = "volumen_gal", nullable = false, precision = 12, scale = 3)
    private BigDecimal volumenGal;

    @Column(nullable = false, length = 12)
    private String origen;

    @Column(name = "registrado_por")
    private Integer registradoPor;

    protected MedicionTanque() {
    }

    public MedicionTanque(Tanque tanque, OffsetDateTime fechaHora, BigDecimal volumenGal, String origen,
            Integer registradoPor) {
        this.tanque = tanque;
        this.fechaHora = fechaHora;
        this.volumenGal = volumenGal;
        this.origen = origen;
        this.registradoPor = registradoPor;
    }

    public Long getId() {
        return id;
    }

    public Tanque getTanque() {
        return tanque;
    }

    public OffsetDateTime getFechaHora() {
        return fechaHora;
    }

    public BigDecimal getVolumenGal() {
        return volumenGal;
    }

    public String getOrigen() {
        return origen;
    }

    public Integer getRegistradoPor() {
        return registradoPor;
    }
}
