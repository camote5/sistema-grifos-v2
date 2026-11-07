package pe.edu.tecsup.grifo.credito;

import java.io.IOException;
import java.util.Arrays;
import org.springframework.web.multipart.MultipartFile;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;

/** Documentos firmados: PDF, JPG o PNG de hasta 5 MB, reconocidos por su contenido y no solo por su nombre. */
final class Adjuntos {

    static final int MAXIMO = 5 * 1024 * 1024;
    private static final String MENSAJE = "Solo se adjuntan PDF, JPG o PNG de hasta 5 MB";

    private Adjuntos() {
    }

    /** El tipo de contenido real del archivo; 422 si no es uno de los permitidos. */
    static String validar(MultipartFile archivo, byte[] contenido) {
        if (archivo == null || contenido.length == 0 || contenido.length > MAXIMO) {
            throw new ReglaDeNegocioException(MENSAJE);
        }
        if (empieza(contenido, 0x25, 0x50, 0x44, 0x46)) {
            return "application/pdf";
        }
        if (empieza(contenido, 0xFF, 0xD8, 0xFF)) {
            return "image/jpeg";
        }
        if (empieza(contenido, 0x89, 0x50, 0x4E, 0x47)) {
            return "image/png";
        }
        throw new ReglaDeNegocioException(MENSAJE);
    }

    static byte[] leer(MultipartFile archivo) {
        try {
            return archivo == null ? new byte[0] : archivo.getBytes();
        } catch (IOException error) {
            throw new ReglaDeNegocioException(MENSAJE);
        }
    }

    static String nombre(MultipartFile archivo) {
        String original = archivo.getOriginalFilename();
        String limpio = original == null ? "documento" : original.replaceAll("[\\\\/\"\\r\\n]", "_").trim();
        return limpio.isEmpty() ? "documento" : limpio.substring(0, Math.min(limpio.length(), 150));
    }

    private static boolean empieza(byte[] datos, int... firma) {
        if (datos.length < firma.length) {
            return false;
        }
        int[] inicio = new int[firma.length];
        for (int i = 0; i < firma.length; i++) {
            inicio[i] = datos[i] & 0xFF;
        }
        return Arrays.equals(inicio, firma);
    }
}
