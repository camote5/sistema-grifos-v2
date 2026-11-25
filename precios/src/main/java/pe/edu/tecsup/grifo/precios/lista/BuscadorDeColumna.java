package pe.edu.tecsup.grifo.precios.lista;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Encuentra el valor de una columna por sus palabras, sin tildes ni mayúsculas. */
public final class BuscadorDeColumna {

    private BuscadorDeColumna() {
    }

    /**
     * La columna leída coincide si contiene todas las palabras del parámetro y la planta es igual. Entre varias que
     * coinciden gana la de menos palabras (la más exacta): "DIESEL B5 S-50" no toma la columna "DIESEL B5 UV S-50".
     */
    public static Optional<BigDecimal> valor(List<ValorLista> valores, Tabla tabla, String planta, String columna) {
        Set<String> buscadas = palabras(columna);
        String plantaNormal = normalizar(planta);
        if (buscadas.isEmpty()) {
            return Optional.empty();
        }
        List<ValorLista> coinciden = valores.stream()
                .filter(v -> v.tabla() == tabla && normalizar(v.planta()).equals(plantaNormal))
                .filter(v -> palabras(v.columna()).containsAll(buscadas))
                .toList();
        if (coinciden.isEmpty()) {
            return Optional.empty();
        }
        int menos = coinciden.stream().mapToInt(v -> palabras(v.columna()).size()).min().orElseThrow();
        List<BigDecimal> candidatos = coinciden.stream()
                .filter(v -> palabras(v.columna()).size() == menos)
                .map(v -> v.valor().stripTrailingZeros()).distinct().toList();
        // dos columnas igual de exactas (o dos valores de una misma columna) con valores distintos: ambiguo
        if (candidatos.size() != 1) {
            return Optional.empty();
        }
        return coinciden.stream().filter(v -> palabras(v.columna()).size() == menos).findFirst()
                .map(ValorLista::valor);
    }

    static Set<String> palabras(String texto) {
        return Arrays.stream(normalizar(texto).split("\\s+"))
                .filter(p -> !p.isEmpty())
                .collect(Collectors.toSet());
    }

    static String normalizar(String texto) {
        if (texto == null) {
            return "";
        }
        return Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "").trim().toUpperCase();
    }
}
