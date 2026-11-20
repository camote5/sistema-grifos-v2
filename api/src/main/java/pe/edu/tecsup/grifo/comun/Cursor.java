package pe.edu.tecsup.grifo.comun;

import java.nio.charset.StandardCharsets;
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
