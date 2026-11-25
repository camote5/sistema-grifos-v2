package pe.edu.tecsup.grifo.precios.calculo;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;

/**
 * Revisor automático con reglas fijas. Orden: Dato presente, Piso, Salto de la lista, Cambio por publicación,
 * Cambio en el día; la primera que falla da el motivo. Sin precio vigente solo rigen las dos primeras.
 */
@Component
public class Revisor {

    public Revision revisar(EntradaRevision e) {
        Parametro p = e.parametro();
        if (e.costo() == null || e.precio() == null) {
            return Revision.retenida("Dato presente: la lista no trae valor para la planta");
        }
        BigDecimal piso = e.costo().add(p.flete()).add(p.margenMinimo());
        if (e.precio().compareTo(piso) < 0) {
            return Revision.retenida("Piso: el precio S/ " + soles(e.precio())
                    + " deja menos del margen mínimo de S/ " + soles(p.margenMinimo())
                    + " (mínimo S/ " + soles(piso) + ")");
        }
        if (e.vigente() == null) {
            return Revision.aprobada();
        }
        if (e.costoAnterior() != null && e.costoAnterior().signum() > 0) {
            BigDecimal salto = e.costo().subtract(e.costoAnterior()).abs()
                    .multiply(BigDecimal.valueOf(100)).divide(e.costoAnterior(), 4, RoundingMode.HALF_UP);
            if (salto.compareTo(p.maxSaltoLista()) > 0) {
                return Revision.retenida("Salto de la lista: el costo cambió " + salto.setScale(1, RoundingMode.HALF_UP)
                        + " % (de S/ " + e.costoAnterior().setScale(4, RoundingMode.HALF_UP) + " a S/ "
                        + e.costo().setScale(4, RoundingMode.HALF_UP) + "), más del máximo de "
                        + p.maxSaltoLista().stripTrailingZeros().toPlainString() + " %");
            }
        }
        BigDecimal cambio = e.precio().subtract(e.vigente()).abs();
        if (cambio.compareTo(p.maxCambio()) > 0) {
            return Revision.retenida("Cambio por publicación: S/ " + soles(cambio)
                    + " supera el máximo de S/ " + soles(p.maxCambio()));
        }
        BigDecimal hoy = e.cambiosHoy() == null ? BigDecimal.ZERO : e.cambiosHoy();
        BigDecimal totalDia = hoy.add(cambio);
        if (totalDia.compareTo(p.maxCambioDia()) > 0) {
            return Revision.retenida("Cambio en el día: S/ " + soles(totalDia)
                    + " (con S/ " + soles(hoy) + " ya publicados hoy) supera el máximo de S/ "
                    + soles(p.maxCambioDia()));
        }
        return Revision.aprobada();
    }

    private static String soles(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
