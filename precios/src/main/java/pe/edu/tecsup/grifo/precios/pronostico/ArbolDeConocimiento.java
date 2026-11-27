package pe.edu.tecsup.grifo.precios.pronostico;

import java.math.BigDecimal;
import java.util.List;

/**
 * El árbol de conocimiento: reglas fijas (no un modelo) que estiman si la próxima lista de Petroperú sube o baja.
 * Un dato ausente o vencido llega como {@code null} y deja su condición «sin dato»: nunca se evalúa como si fuera de hoy.
 */
public final class ArbolDeConocimiento {

    public enum Resultado {
        SUBIDA_PROBABLE("Próxima lista: probable subida", Sentido.SUBE),
        SUBIDA_POSIBLE("Próxima lista: posible subida", Sentido.SUBE),
        BAJADA_PROBABLE("Próxima lista: probable bajada", Sentido.BAJA),
        BAJADA_POSIBLE("Próxima lista: posible bajada", Sentido.BAJA),
        SIN_CAMBIO("Próxima lista: sin cambio esperado", Sentido.ESTABLE),
        NO_ESTIMABLE("Próxima lista: no se puede estimar", null);

        private final String titulo;
        private final Sentido sentido;

        Resultado(String titulo, Sentido sentido) {
            this.titulo = titulo;
            this.sentido = sentido;
        }

        public String titulo() {
            return titulo;
        }

        /** El sentido que anuncia ({@code null} si no estima nada). */
        public Sentido sentido() {
            return sentido;
        }
    }

    public enum Sentido { SUBE, BAJA, ESTABLE }

    public record Umbrales(BigDecimal brent3dPct, BigDecimal tc7dPct, BigDecimal margenDias,
            BigDecimal cambioMinimoPct) {
    }

    /** Variaciones y días de hoy; {@code null} = sin dato (ausente, vencido o sin historial). */
    public record Entrada(BigDecimal brent3dPct, BigDecimal tc7dPct, Long diasDesdeLista,
            BigDecimal intervaloMedioDias) {
    }

    public record Evaluacion(Resultado resultado, List<Panorama.Condicion> condiciones) {
    }

    private ArbolDeConocimiento() {
    }

    public static Evaluacion evaluar(Entrada e, Umbrales u) {
        Boolean brentFuera = e.brent3dPct() == null ? null : e.brent3dPct().abs().compareTo(u.brent3dPct()) > 0;
        Boolean dolarFuera = e.tc7dPct() == null ? null : e.tc7dPct().abs().compareTo(u.tc7dPct()) > 0;
        BigDecimal minimoDias = e.intervaloMedioDias() == null ? null : e.intervaloMedioDias().subtract(u.margenDias());
        Boolean tocaLista = e.diasDesdeLista() == null || minimoDias == null ? null
                : BigDecimal.valueOf(e.diasDesdeLista()).compareTo(minimoDias) >= 0;
        List<Panorama.Condicion> condiciones = List.of(
                new Panorama.Condicion("Brent: sube o baja más de " + numero(u.brent3dPct()) + " % en 3 días", pct(e.brent3dPct()),
                        brentFuera),
                new Panorama.Condicion("Dólar: sube o baja más de " + numero(u.tc7dPct()) + " % en 7 días", pct(e.tc7dPct()),
                        dolarFuera),
                new Panorama.Condicion(minimoDias == null ? "Días desde la última lista ≥ el intervalo habitual"
                        : "Días desde la última lista ≥ " + numero(minimoDias), dias(e), tocaLista));
        return new Evaluacion(decidir(e, u, brentFuera, tocaLista), condiciones);
    }

    private static Resultado decidir(Entrada e, Umbrales u, Boolean brentFuera, Boolean tocaLista) {
        if (brentFuera == null) {
            return Resultado.NO_ESTIMABLE;
        }
        if (brentFuera) {
            boolean sube = e.brent3dPct().signum() > 0;
            boolean probable = Boolean.TRUE.equals(tocaLista);
            return sube ? (probable ? Resultado.SUBIDA_PROBABLE : Resultado.SUBIDA_POSIBLE)
                    : (probable ? Resultado.BAJADA_PROBABLE : Resultado.BAJADA_POSIBLE);
        }
        if (e.tc7dPct() == null) {
            return Resultado.NO_ESTIMABLE;   // sin dólar no se puede asegurar que no cambie
        }
        if (e.tc7dPct().compareTo(u.tc7dPct()) > 0) {
            return Resultado.SUBIDA_POSIBLE;
        }
        if (e.tc7dPct().compareTo(u.tc7dPct().negate()) < 0) {
            return Resultado.BAJADA_POSIBLE;
        }
        return Resultado.SIN_CAMBIO;
    }

    /** «+6.1 %» / «-0.4 %»; {@code null} si falta el dato. */
    static String pct(BigDecimal v) {
        return v == null ? null : (v.signum() >= 0 ? "+" : "") + v.toPlainString() + " %";
    }

    static String numero(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    private static String dias(Entrada e) {
        if (e.diasDesdeLista() == null) {
            return null;
        }
        String dias = e.diasDesdeLista() + (e.diasDesdeLista() == 1 ? " día" : " días");
        return e.intervaloMedioDias() == null ? dias + " (sin promedio aún)"
                : dias + " de " + numero(e.intervaloMedioDias());
    }
}
