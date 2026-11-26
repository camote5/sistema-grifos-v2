package pe.edu.tecsup.grifo.central;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * El dueño es una cuenta del centro, pero en la celda todo lo que alguien hace queda a nombre de un usuario local.
 * Por eso cada dueño del centro tiene aquí una cuenta espejo «nombre@centro» con rol DUENO: se crea sola la primera
 * vez que aparece y su contraseña es un valor al azar que nadie conoce. Además el ingreso de la sede no las admite y el panel no las muestra ni las deja editar: nadie de la sede
 * puede actuar a nombre del dueño.
 */
@Service
public class DuenoDelCentro {

    static final String SUFIJO = "@centro";
    private static final int LARGO_MAXIMO = 40;

    private final UsuarioRepository usuarios;
    private final PasswordEncoder claves;
    private final JdbcTemplate jdbc;

    public DuenoDelCentro(UsuarioRepository usuarios, PasswordEncoder claves, JdbcTemplate jdbc) {
        this.usuarios = usuarios;
        this.claves = claves;
        this.jdbc = jdbc;
    }

    /** El nombre de la cuenta espejo de ese dueño del centro. */
    public static String nombreLocal(String usernameDelCentro) {
        String base = usernameDelCentro == null || usernameDelCentro.isBlank() ? "dueno" : usernameDelCentro.strip();
        int maximo = LARGO_MAXIMO - SUFIJO.length();
        return (base.length() > maximo ? base.substring(0, maximo) : base) + SUFIJO;
    }

    /** true si ese nombre es el de una cuenta espejo: no se edita desde el panel ni sirve para ingresar a la sede. */
    public static boolean esEspejo(String username) {
        return username != null && username.endsWith(SUFIJO);
    }

    /**
     * El usuario local de ese dueño; lo crea si todavía no existe. Dos peticiones a la vez no chocan: la que llega
     * segunda no inserta nada (ON CONFLICT) y lee la fila de la primera.
     */
    @Transactional
    public Usuario usuarioDe(String usernameDelCentro) {
        String nombre = nombreLocal(usernameDelCentro);
        return usuarios.findByUsername(nombre).orElseGet(() -> {
            jdbc.update("INSERT INTO usuario (username, password_hash, rol_id) SELECT ?, ?, id FROM rol"
                    + " WHERE codigo = 'DUENO' ON CONFLICT (username) DO NOTHING", nombre,
                    claves.encode(UUID.randomUUID().toString() + UUID.randomUUID()));
            return usuarios.findByUsername(nombre)
                    .orElseThrow(() -> new IllegalStateException("No se pudo crear la cuenta " + nombre));
        });
    }
}
