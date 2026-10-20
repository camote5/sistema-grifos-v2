package pe.edu.tecsup.grifo.comun;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * Secretos aleatorios y su hash. Las credenciales de las terminales se guardan solo como hash
 * SHA-256: son aleatorias de 256 bits, así que no necesitan un hash lento como BCrypt.
 */
public final class Secretos {

    /** Sin 0/O ni 1/I/L: el código de activación se escribe a mano. */
    private static final String ALFABETO_CODIGO = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
    private static final SecureRandom AZAR = new SecureRandom();

    private Secretos() {
    }

    /** Credencial larga para guardar en el equipo: 32 bytes en Base64 URL. */
    public static String credencial() {
        byte[] bytes = new byte[32];
        AZAR.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Código corto para escribir a mano, con el formato XXXX-XXXX. */
    public static String codigoDeActivacion() {
        StringBuilder codigo = new StringBuilder(9);
        for (int i = 0; i < 8; i++) {
            if (i == 4) {
                codigo.append('-');
            }
            codigo.append(ALFABETO_CODIGO.charAt(AZAR.nextInt(ALFABETO_CODIGO.length())));
        }
        return codigo.toString();
    }

    public static String sha256(String texto) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 no disponible", e);
        }
    }
}
