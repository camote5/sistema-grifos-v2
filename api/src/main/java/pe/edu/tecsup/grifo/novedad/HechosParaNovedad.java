package pe.edu.tecsup.grifo.novedad;

import java.math.BigDecimal;

/**
 * Hechos que solo necesitan las novedades (docs/v2/backend.md 4.29): llevan lo que los avisos en vivo no traen (el
 * precio anterior, el origen, quién lo hizo). Se publican junto a PrecioCambiado y EstacionBloqueada, que no cambian.
 */
public final class HechosParaNovedad {

    private HechosParaNovedad() {
    }

    /**
     * El precio vigente cambió. origen: el que informa ms-precios (AUTOMATICO, MANUAL...), null si se cambió en la
     * sede. usuarioId: quien lo cambió en la sede, null si vino de ms-precios.
     */
    public record PrecioAplicado(Integer productoId, Short estacionId, BigDecimal anterior, BigDecimal nuevo,
            String origen, Integer usuarioId) {
    }

    /** Una estación se bloqueó o se desbloqueó; usuarioId: quien lo hizo (también si lo ordenó el dueño). */
    public record BloqueoCambiado(Short estacionId, boolean bloqueada, String motivo, Integer usuarioId) {
    }
}
