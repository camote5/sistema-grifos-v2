package pe.edu.tecsup.grifo.precios.lista;

import java.math.BigDecimal;

/** Un valor de la lista: tabla, planta, nombre de la columna leída y el precio (S/ por galón, o por kg en el GLP). */
public record ValorLista(Tabla tabla, String planta, String columna, BigDecimal valor) {
}
