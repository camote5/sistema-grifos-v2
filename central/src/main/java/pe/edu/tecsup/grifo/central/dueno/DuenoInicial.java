package pe.edu.tecsup.grifo.central.dueno;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * La primera cuenta del dueño sale de la configuración (GRIFO_CENTRAL_DUENO_USERNAME y _PASSWORD) y solo se crea si
 * todavía no hay ninguna: después, cambiar esas variables no toca nada.
 */
@Component
public class DuenoInicial implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DuenoInicial.class);
    static final int LARGO_MINIMO = 8;
    /** bcrypt no admite más de 72 bytes. */
    static final int LARGO_MAXIMO = 72;
    /** Cada sede le crea al dueño una cuenta espejo «usuario@centro» de 40 caracteres como mucho. */
    static final int LARGO_DEL_USUARIO = 33;

    private final DuenoRepository duenos;
    private final PasswordEncoder claves;
    private final String username;
    private final String password;
    private final String nombre;

    public DuenoInicial(DuenoRepository duenos, PasswordEncoder claves,
            @Value("${grifo.central.dueno.username:}") String username,
            @Value("${grifo.central.dueno.password:}") String password,
            @Value("${grifo.central.dueno.nombre:Dueño}") String nombre) {
        this.duenos = duenos;
        this.claves = claves;
        this.username = username;
        this.password = password;
        this.nombre = nombre;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        crearSiFalta(username, password, nombre);
    }

    @Transactional
    public void crearSiFalta(String username, String password, String nombre) {
        if (duenos.count() > 0) {
            return;
        }
        String usuario = Ingreso.normalizar(username);
        if (usuario.isEmpty() || password == null || password.isBlank()) {
            log.warn("No hay ninguna cuenta de dueño y faltan GRIFO_CENTRAL_DUENO_USERNAME o _PASSWORD: nadie puede ingresar");
            return;
        }
        if (password.length() < LARGO_MINIMO
                || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > LARGO_MAXIMO) {
            log.warn("GRIFO_CENTRAL_DUENO_PASSWORD debe tener entre {} y {} caracteres: no se creó la cuenta del dueño",
                    LARGO_MINIMO, LARGO_MAXIMO);
            return;
        }
        if (usuario.length() > LARGO_DEL_USUARIO) {
            log.warn("GRIFO_CENTRAL_DUENO_USERNAME tiene más de {} caracteres: no se creó la cuenta del dueño",
                    LARGO_DEL_USUARIO);
            return;
        }
        duenos.save(new Dueno(usuario, nombre == null || nombre.isBlank() ? "Dueño" : nombre.strip(), claves.encode(password)));
        log.info("Cuenta del dueño «{}» creada desde la configuración", usuario);
    }
}
