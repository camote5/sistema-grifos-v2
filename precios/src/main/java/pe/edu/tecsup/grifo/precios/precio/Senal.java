package pe.edu.tecsup.grifo.precios.precio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** Dato de contexto (tipo de cambio, Brent): se guarda, pero el cálculo v1 no lo usa. */
@Entity
@Table(name = "senal")
public class Senal {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String tipo;

    @Column(nullable = false, precision = 20, scale = 14)
    private BigDecimal valor;

    @Column(nullable = false)
    private String fuente;

    @Column(name = "fecha_dato")
    private OffsetDateTime fechaDato;

    @Column(name = "leida_en", nullable = false)
    private OffsetDateTime leidaEn;

    protected Senal() {
    }

    public Senal(String tipo, BigDecimal valor, String fuente, OffsetDateTime fechaDato, OffsetDateTime leidaEn) {
        this.tipo = tipo;
        this.valor = valor;
        this.fuente = fuente;
        this.fechaDato = fechaDato;
        this.leidaEn = leidaEn;
    }

    public Long getId() {
        return id;
    }

    public String getTipo() {
        return tipo;
    }

    public BigDecimal getValor() {
        return valor;
    }

    public String getFuente() {
        return fuente;
    }

    public OffsetDateTime getFechaDato() {
        return fechaDato;
    }

    public OffsetDateTime getLeidaEn() {
        return leidaEn;
    }
}
