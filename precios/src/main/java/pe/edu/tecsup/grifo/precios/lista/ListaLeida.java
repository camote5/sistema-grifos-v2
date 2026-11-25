package pe.edu.tecsup.grifo.precios.lista;

import java.time.LocalDate;
import java.util.List;

/** Resultado de leer un PDF: número de lista, fecha de vigencia (rige desde las 00:00 de Lima) y todos sus valores. */
public record ListaLeida(String numero, LocalDate vigenteDesde, List<ValorLista> valores) {
}
