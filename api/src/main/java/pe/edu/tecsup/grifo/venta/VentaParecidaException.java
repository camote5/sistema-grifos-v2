package pe.edu.tecsup.grifo.venta;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/** La venta se parece a una reciente de la misma caja: no se guarda hasta que el operador confirme. Se responde 409. */
public class VentaParecidaException extends RuntimeException {

    public static final String CODIGO = "VENTA_PARECIDA";

    /** La venta anterior: comprobante es su número completo, o nulo si no tiene. */
    public record Parecida(Long ventaId, String comprobante, OffsetDateTime fechaHora, BigDecimal total,
            long haceSegundos) {
    }

    private final transient Parecida parecida;

    public VentaParecidaException(Parecida parecida) {
        super("Hace " + parecida.haceSegundos() + " s registraste una venta igual. Confirma si es otra venta");
        this.parecida = parecida;
    }

    public Parecida getParecida() {
        return parecida;
    }
}
