package pe.edu.tecsup.grifo.precios.pronostico;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Lo que ve el dueño de los precios: las señales con su variación, el pronóstico de la próxima lista de Petroperú
 * (un árbol de reglas fijas, nunca un modelo) y las alertas. Todas las cifras salen de código.
 */
public record Panorama(OffsetDateTime generadoEn, List<Senal> senales, Pronostico pronostico, List<Alerta> alertas) {

    /**
     * {@code variacionPct}: cambio porcentual frente a hace {@code dias} días (1 decimal), {@code null} si no hay dato
     * en esa ventana. {@code vigente}: el último dato tiene menos de 48 horas.
     */
    public record Senal(String tipo, BigDecimal valor, String unidad, OffsetDateTime fechaDato,
            BigDecimal variacionPct, int dias, boolean vigente) {
    }

    /** {@code cumple}: {@code null} cuando no hay dato para evaluarla. {@code valorHoy} ya viene escrito. */
    public record Condicion(String texto, String valorHoy, Boolean cumple) {
    }

    /**
     * {@code aciertoPct} solo con 5 listas repasadas o más; {@code rangoMin}/{@code rangoMax} (S/) solo con 3 casos
     * pasados de la misma hoja del árbol.
     */
    public record Pronostico(String resultado, String titulo, List<Condicion> condiciones, int aciertos, int repasadas,
            BigDecimal aciertoPct, BigDecimal rangoMin, BigDecimal rangoMax, String productoDelRango) {
    }

    /** {@code gravedad}: ALTA o MEDIA. {@code sede} y {@code producto} solo en las alertas de un combustible. */
    public record Alerta(String tipo, String gravedad, String titulo, String detalle, String sede, String producto,
            OffsetDateTime desde) {
    }
}
