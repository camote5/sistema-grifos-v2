package pe.edu.tecsup.grifo.credito;

import java.util.Locale;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;

/** Placas peruanas normalizadas: mayúsculas, sin espacios ni guiones (ABC-123 → ABC123). */
public final class Placas {

    private Placas() {
    }

    public static String normalizar(String texto) {
        String limpia = texto == null ? "" : texto.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (!limpia.matches("^[A-Z0-9]{6,7}$")) {
            throw new ReglaDeNegocioException("La placa debe tener 6 o 7 letras y números");
        }
        return limpia;
    }
}
