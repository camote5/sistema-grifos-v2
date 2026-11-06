package pe.edu.tecsup.grifo.credito;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/** El corte mensual de un mes ya ejecutado: así corre una sola vez aunque la API se reinicie. */
@Entity
@Table(name = "corte_credito")
public class CorteCredito {

    @Id
    private LocalDate mes;

    @Column(name = "ejecutado_en", nullable = false)
    private OffsetDateTime ejecutadoEn;

    protected CorteCredito() {
    }

    public CorteCredito(LocalDate mes, OffsetDateTime ejecutadoEn) {
        this.mes = mes;
        this.ejecutadoEn = ejecutadoEn;
    }

    public LocalDate getMes() {
        return mes;
    }
}
