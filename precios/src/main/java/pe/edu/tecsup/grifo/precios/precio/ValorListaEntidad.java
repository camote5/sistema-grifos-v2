package pe.edu.tecsup.grifo.precios.precio;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;

@Entity
@Table(name = "valor_lista")
public class ValorListaEntidad {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "lista_id", nullable = false)
    private Long listaId;

    @Column(nullable = false)
    private String tabla;

    @Column(nullable = false)
    private String planta;

    @Column(nullable = false)
    private String columna;

    @Column(nullable = false, precision = 10, scale = 4)
    private BigDecimal valor;

    protected ValorListaEntidad() {
    }

    public ValorListaEntidad(Long listaId, String tabla, String planta, String columna, BigDecimal valor) {
        this.listaId = listaId;
        this.tabla = tabla;
        this.planta = planta;
        this.columna = columna;
        this.valor = valor;
    }

    public Long getId() {
        return id;
    }

    public Long getListaId() {
        return listaId;
    }

    public String getTabla() {
        return tabla;
    }

    public String getPlanta() {
        return planta;
    }

    public String getColumna() {
        return columna;
    }

    public BigDecimal getValor() {
        return valor;
    }
}
