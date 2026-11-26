package pe.edu.tecsup.grifo.central;

import java.util.UUID;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * El dueño es una cuenta del centro, pero en la celda todo lo que alguien hace queda a nombre de un usuario local.
 * Por eso cada dueño del centro tiene aquí una cuenta espejo «nombre@centro» con rol DUENO: se crea sola la primera
 * vez que aparece y su contraseña es un valor al azar que nadie conoce, así que no sirve para ingresar a la sede.
 */
@Service
public class DuenoDelCentro {

    static final String SUFIJO = "@centro";
    private static final int LARGO_MAXIMO = 40;

    private final UsuarioRepository usuarios;
    private final RolRepository roles;
    private final PasswordEncoder claves;

    public DuenoDelCentro(UsuarioRepository usuarios, RolRepository roles, PasswordEncoder claves) {
        this.usuarios = usuarios;
        this.roles = roles;
        this.claves = claves;
    }

    /** El nombre de la cuenta espejo de ese dueño del centro. */
    public static String nombreLocal(String usernameDelCentro) {
        String base = usernameDelCentro == null || usernameDelCentro.isBlank() ? "dueno" : usernameDelCentro.strip();
        int maximo = LARGO_MAXIMO - SUFIJO.length();
        return (base.length() > maximo ? base.substring(0, maximo) : base) + SUFIJO;
    }

    /** El id del usuario local de ese dueño; lo crea si todavía no existe. */
    @Transactional
    public synchronized Usuario usuarioDe(String usernameDelCentro) {
        String nombre = nombreLocal(usernameDelCentro);
        return usuarios.findByUsername(nombre).orElseGet(() -> usuarios.save(new Usuario(nombre, null,
                claves.encode(UUID.randomUUID().toString() + UUID.randomUUID()),
                roles.findByCodigo("DUENO").orElseThrow(() -> new IllegalStateException("Falta el rol DUENO")))));
    }
}
