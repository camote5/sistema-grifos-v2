package pe.edu.tecsup.grifo.comun;

import java.nio.charset.StandardCharsets;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;

/**
 * Cursor de las listas por partes: la clave de orden (fecha y hora en ISO-8601) y el id de la
 * última fila entregada. Viaja como texto opaco en la cabecera X-Siguiente.
 */
public record Cursor(String clave, long id) {

    public static final String INVALIDO = "El cursor no es válido";

    public String codificar() {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString((clave + "|" + id).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * El día (hora de Lima) de la clave cuando el pedido no trae fecha: solo hoy o ayer, el caso de una lista
     * abierta antes de la medianoche. Otro día, o una clave fuera de rango, es un cursor inválido: así una
     * clave alterada no llega a la base.
     */
    public static LocalDate diaReciente(OffsetDateTime clave) {
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        LocalDate dia;
        try {
            dia = clave.atZoneSameInstant(Fechas.ZONA).toLocalDate();
        } catch (DateTimeException e) {
            throw new ReglaDeNegocioException(INVALIDO);
        }
        if (dia.isAfter(hoy) || dia.isBefore(hoy.minusDays(1))) {
            throw new ReglaDeNegocioException(INVALIDO);
        }
        return dia;
    }

    public static Cursor decodificar(String texto) {
        try {
            String plano = new String(Base64.getUrlDecoder().decode(texto), StandardCharsets.UTF_8);
            int corte = plano.lastIndexOf('|');
            if (corte < 1) {
                throw new IllegalArgumentException("sin separador");
            }
            return new Cursor(plano.substring(0, corte), Long.parseLong(plano.substring(corte + 1)));
        } catch (IllegalArgumentException e) {
            throw new ReglaDeNegocioException(INVALIDO);
        }
    }
}
