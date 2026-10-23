package pe.edu.tecsup.grifo.comun;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Cantidad en una unidad de venta (GAL, L, M3). Galones y metros cúbicos no se suman entre sí:
 * los totales se dan como una lista de volúmenes, uno por unidad (docs/v2/backend.md, sección 1).
 */
public record Volumen(String unidad, BigDecimal cantidad) {

    private static final List<String> ORDEN = List.of("GAL", "L", "M3", "UND");

    /** Suma por unidad, en el orden gal, L, m³. Sin volúmenes, lista vacía. */
    public static List<Volumen> sumar(Stream<Volumen> volumenes) {
        Map<String, BigDecimal> porUnidad = volumenes.collect(Collectors.toMap(Volumen::unidad, Volumen::cantidad,
                BigDecimal::add, () -> new TreeMap<>(Comparator.comparingInt(Volumen::posicion))));
        return porUnidad.entrySet().stream().map(e -> new Volumen(e.getKey(), e.getValue())).toList();
    }

    private static int posicion(String unidad) {
        int i = ORDEN.indexOf(unidad);
        return i < 0 ? ORDEN.size() : i;
    }
}
