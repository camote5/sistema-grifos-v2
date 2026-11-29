package pe.edu.tecsup.grifo.precios.precio;

import java.math.BigDecimal;

/**
 * El precio de emergencia se aleja demasiado del último publicado y falta la comprobación que evita un error de
 * dedo: confirmar el salto ({@code CONFIRMAR}) o escribir el precio dos veces ({@code REPETIR}). No es un rechazo:
 * el dueño es la última instancia y, con la comprobación, se publica.
 */
public class ConfirmacionRequeridaException extends RuntimeException {

    public static final String CONFIRMAR = "CONFIRMAR";
    public static final String REPETIR = "REPETIR";

    private final String confirmacion;
    private final BigDecimal precioAnterior;
    private final BigDecimal precioNuevo;
    private final BigDecimal variacionPct;

    public ConfirmacionRequeridaException(String confirmacion, BigDecimal precioAnterior, BigDecimal precioNuevo,
            BigDecimal variacionPct, String mensaje) {
        super(mensaje);
        this.confirmacion = confirmacion;
        this.precioAnterior = precioAnterior;
        this.precioNuevo = precioNuevo;
        this.variacionPct = variacionPct;
    }

    public String getConfirmacion() {
        return confirmacion;
    }

    public BigDecimal getPrecioAnterior() {
        return precioAnterior;
    }

    public BigDecimal getPrecioNuevo() {
        return precioNuevo;
    }

    /** Con signo: negativa si el precio baja. */
    public BigDecimal getVariacionPct() {
        return variacionPct;
    }
}
