package pe.edu.tecsup.grifo.central.sede;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Las claves con que las celdas se identifican. Son largas y al azar, así que se guarda su SHA-256 (no hace falta un
 * hash lento como con las contraseñas) y se comparan en tiempo constante.
 */
@Component
public class ClavesDeCelda {

    private static final String LETRAS = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789";
    private static final int LARGO = 48;

    private final SecureRandom azar = new SecureRandom();
    private final SedeRepository sedes;

    public ClavesDeCelda(SedeRepository sedes) {
        this.sedes = sedes;
    }

    public String nueva() {
        StringBuilder clave = new StringBuilder(LARGO);
        for (int i = 0; i < LARGO; i++) {
            clave.append(LETRAS.charAt(azar.nextInt(LETRAS.length())));
        }
        return clave.toString();
    }

    public static String hash(String clave) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(clave.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** true si esa es la clave de esa sede y la sede está activa. */
    @Transactional(readOnly = true)
    public boolean coincide(String codigo, String clave) {
        byte[] enviada = hash(clave).getBytes(StandardCharsets.US_ASCII);
        // Con una sede que no existe se compara igual, contra un hash que nunca coincide.
        String guardada = sedes.findByCodigo(codigo.strip().toUpperCase(Locale.ROOT)).filter(Sede::isActiva)
                .map(Sede::getClaveHash).orElse("0".repeat(64));
        return MessageDigest.isEqual(enviada, guardada.getBytes(StandardCharsets.US_ASCII));
    }
}
