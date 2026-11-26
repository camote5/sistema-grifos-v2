package pe.edu.tecsup.grifo.central.dueno;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.central.comun.CredencialesInvalidasException;
import pe.edu.tecsup.grifo.central.comun.DemasiadosIntentosException;
import pe.edu.tecsup.grifo.central.comun.Fechas;
import pe.edu.tecsup.grifo.central.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.central.comun.ReglaDeNegocioException;

/** El ingreso del dueño, con el mismo freno que las sedes: 5 fallos seguidos hacen esperar 15 minutos. */
@Service
public class Ingreso {

    static final int MAXIMO_DE_INTENTOS = 5;
    static final Duration ESPERA = Duration.ofMinutes(15);
    private static final String INCORRECTO = "Usuario o contraseña incorrectos";

    private final DuenoRepository duenos;
    private final PasswordEncoder claves;
    /** Para gastar el mismo tiempo cuando el usuario no existe: no se distingue por la demora. */
    private final String hashDeRelleno;

    public Ingreso(DuenoRepository duenos, PasswordEncoder claves) {
        this.duenos = duenos;
        this.claves = claves;
        this.hashDeRelleno = claves.encode("relleno-sin-uso");
    }

    public static String normalizar(String username) {
        return username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
    }

    /** noRollbackFor: el fallo contado se guarda aunque el ingreso termine en 401. */
    @Transactional(noRollbackFor = {CredencialesInvalidasException.class, DemasiadosIntentosException.class})
    public Dueno ingresar(String username, String password) {
        Dueno dueno = duenos.findByUsername(normalizar(username)).orElse(null);
        if (dueno == null) {
            claves.matches(password == null ? "" : password, hashDeRelleno);
            throw new CredencialesInvalidasException(INCORRECTO);
        }
        OffsetDateTime ahora = Fechas.ahora();
        if (dueno.estaEnEspera(ahora)) {
            throw new DemasiadosIntentosException("Demasiados intentos fallidos. Vuelve a intentarlo en unos minutos");
        }
        if (!dueno.isActivo() || !claves.matches(password == null ? "" : password, dueno.getPasswordHash())) {
            if (!dueno.isActivo()) {
                throw new CredencialesInvalidasException(INCORRECTO);
            }
            int quedan = dueno.fallo(MAXIMO_DE_INTENTOS, ahora.plus(ESPERA));
            if (quedan == 0) {
                throw new DemasiadosIntentosException("Demasiados intentos fallidos. Vuelve a intentarlo en 15 minutos");
            }
            throw new CredencialesInvalidasException(INCORRECTO + ". Te quedan " + quedan
                    + (quedan == 1 ? " intento" : " intentos"));
        }
        dueno.ingresoCorrecto();
        return dueno;
    }

    @Transactional(readOnly = true)
    public Dueno porUsername(String username) {
        return duenos.findByUsername(username).filter(Dueno::isActivo)
                .orElseThrow(() -> new RecursoNoEncontradoException("La cuenta ya no existe"));
    }

    @Transactional
    public void cambiarClave(String username, String actual, String nueva) {
        Dueno dueno = porUsername(username);
        if (!claves.matches(actual, dueno.getPasswordHash())) {
            throw new ReglaDeNegocioException("La contraseña actual no es correcta");
        }
        dueno.cambiarClave(claves.encode(nueva));
    }
}
