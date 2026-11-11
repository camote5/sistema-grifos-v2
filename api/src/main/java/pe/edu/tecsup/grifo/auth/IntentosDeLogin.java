package pe.edu.tecsup.grifo.auth;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * La cuenta de contraseñas incorrectas por nombre de usuario (V23, docs/v2/backend.md 4.2). Se lleva por
 * el nombre tal como lo busca el ingreso, exista o no la cuenta: así un atacante no distingue cuáles
 * existen. Vive en la base, no en memoria, para que valga con varias instancias de la API. Los métodos
 * corren dentro de la transacción del ingreso.
 */
@Component
class IntentosDeLogin {

    /** Contraseñas incorrectas seguidas antes de bloquear, y por cuánto tiempo. */
    static final int INTENTOS = 5;
    static final Duration BLOQUEO = Duration.ofMinutes(15);
    /** Un registro sin movimiento en este tiempo ya no sirve y se borra. */
    static final Duration VIGENCIA = Duration.ofHours(24);
    /** El largo de usuario.username: un nombre más largo no puede existir y no se guarda. */
    static final int LARGO_MAXIMO = 40;

    private final JdbcTemplate jdbc;

    IntentosDeLogin(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Lanza DemasiadosIntentosException si el nombre sigue bloqueado; deja su registro tomado hasta el final. */
    void exigirSinBloqueo(String username, OffsetDateTime ahora) {
        if (username.length() > LARGO_MAXIMO) {
            return;
        }
        List<Timestamp> hasta = jdbc.queryForList(
                "SELECT bloqueado_hasta FROM intento_login WHERE username = ? FOR UPDATE", Timestamp.class, username);
        if (!hasta.isEmpty() && hasta.get(0) != null && hasta.get(0).toInstant().isAfter(ahora.toInstant())) {
            long segundos = Duration.between(ahora.toInstant(), hasta.get(0).toInstant()).toSeconds();
            throw new DemasiadosIntentosException(Math.max(1, (segundos + 59) / 60));
        }
    }

    /** Cuenta una contraseña incorrecta y devuelve cuántos intentos quedan; con 0, el nombre quedó bloqueado. */
    int fallar(String username, OffsetDateTime ahora) {
        if (username.length() > LARGO_MAXIMO) {
            return -1;
        }
        Timestamp momento = Timestamp.from(ahora.toInstant());
        jdbc.update("DELETE FROM intento_login WHERE actualizado_en < ? AND username <> ?",
                Timestamp.from(ahora.minus(VIGENCIA).toInstant()), username);
        int intentos = jdbc.queryForObject("""
                INSERT INTO intento_login (username, intentos, actualizado_en) VALUES (?, 1, ?)
                ON CONFLICT (username) DO UPDATE
                    SET intentos = intento_login.intentos + 1, actualizado_en = EXCLUDED.actualizado_en
                RETURNING intentos""", Integer.class, username, momento);
        if (intentos < INTENTOS) {
            return INTENTOS - intentos;
        }
        jdbc.update("UPDATE intento_login SET intentos = 0, bloqueado_hasta = ? WHERE username = ?",
                Timestamp.from(ahora.plus(BLOQUEO).toInstant()), username);
        return 0;
    }

    /** Un ingreso correcto borra la cuenta de fallos. */
    void acertar(String username) {
        if (username.length() <= LARGO_MAXIMO) {
            jdbc.update("DELETE FROM intento_login WHERE username = ?", username);
        }
    }
}
