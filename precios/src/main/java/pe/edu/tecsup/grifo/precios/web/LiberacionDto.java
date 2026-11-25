package pe.edu.tecsup.grifo.precios.web;

/** La emergencia se liberó; {@code calculo} es lo que el revisor hizo con el cálculo automático (publicado o retenido). */
public record LiberacionDto(boolean liberada, CalculoDto calculo) {
}
