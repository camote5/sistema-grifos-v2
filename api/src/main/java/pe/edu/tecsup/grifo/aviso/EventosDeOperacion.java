package pe.edu.tecsup.grifo.aviso;

import java.math.BigDecimal;

/**
 * Hechos de la operación que se avisan en vivo (docs/v2/backend.md, 4.2). Los servicios los publican
 * dentro de su transacción y AvisosEnVivo los envía solo después del commit: nunca llega un aviso de
 * algo que se deshizo.
 */
public final class EventosDeOperacion {

    private EventosDeOperacion() {
    }

    /** Venta nueva (no la repetida). medio: el único con que se pagó, o MIXTO si se pagó con más de uno. */
    public record VentaRegistrada(Long ventaId, Short estacionId, Integer islaId, Integer cajaId, BigDecimal total,
            String medio) {
    }

    /**
     * El comprobante cambió de estado ante SUNAT (enviado, aceptado, rechazado, observado...). Un reintento
     * que lo deja en el mismo estado no se avisa.
     */
    public record ComprobanteActualizado(Long comprobanteId, Long ventaId, Short estacionId, String estado) {
    }

    /** Una caja se abrió, se entregó o se cerró. */
    public record CajaCambiada(Integer cajaId, Short estacionId, Integer operadorId, String estado) {
    }

    /** El precio vigente de un producto cambió; estacionId null = vale para todas las estaciones. */
    public record PrecioCambiado(Integer productoId, BigDecimal precio, Short estacionId) {
    }

    /** Una estación se bloqueó o se desbloqueó. */
    public record EstacionBloqueada(Short estacionId, boolean bloqueada, String motivo) {
    }
}
