package pe.edu.tecsup.grifo.facturacion;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import pe.edu.tecsup.grifo.estacion.Estacion;

/**
 * Serie de comprobantes de una estación (F001, B001, FC01…). ultimoNumero no se toca desde JPA: lo
 * incrementa Correlativos con UPDATE … RETURNING para que el número sea atómico.
 */
@Entity
@Table(name = "serie_comprobante")
public class SerieComprobante {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Short id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "estacion_id", nullable = false)
    private Estacion estacion;

    @Column(nullable = false, length = 2)
    private String tipo;

    @Column(nullable = false, unique = true, length = 4)
    private String serie;

    @Column(name = "ultimo_numero", nullable = false, insertable = false, updatable = false)
    private Integer ultimoNumero;

    @Column(nullable = false)
    private boolean activa = true;

    protected SerieComprobante() {
    }

    public SerieComprobante(Estacion estacion, String tipo, String serie) {
        this.estacion = estacion;
        this.tipo = tipo;
        this.serie = serie;
    }

    public Short getId() {
        return id;
    }

    public Estacion getEstacion() {
        return estacion;
    }

    public String getTipo() {
        return tipo;
    }

    public String getSerie() {
        return serie;
    }

    public Integer getUltimoNumero() {
        return ultimoNumero;
    }

    public boolean estaActiva() {
        return activa;
    }
}
