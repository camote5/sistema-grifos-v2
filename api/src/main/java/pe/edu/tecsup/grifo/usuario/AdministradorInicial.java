package pe.edu.tecsup.grifo.usuario;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Crea el primer administrador si la base no tiene ningún usuario.
 *
 * Sin esto no habría forma de entrar: el registro exige ser ADMIN, y no existe ningún ADMIN
 * hasta que alguien lo crea. Solo actúa con la tabla vacía; nunca modifica usuarios existentes.
 */
@Component
public class AdministradorInicial implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdministradorInicial.class);
    /** Quien figura como registrador de los precios que trae ms-precios (V29). Inactiva, sin clave usable. */
    public static final String CUENTA_DE_PRECIOS = "servicio.precios";
    private static final String CLAVE_DE_DESARROLLO = "admin12345";

    private final UsuarioRepository usuarios;
    private final RolRepository roles;
    private final PasswordEncoder passwordEncoder;
    private final String username;
    private final String password;

    public AdministradorInicial(UsuarioRepository usuarios, RolRepository roles, PasswordEncoder passwordEncoder,
            @Value("${grifo.admin.username}") String username,
            @Value("${grifo.admin.password}") String password) {
        this.usuarios = usuarios;
        this.roles = roles;
        this.passwordEncoder = passwordEncoder;
        this.username = username;
        this.password = password;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        // La cuenta técnica de ms-precios (V29) existe desde la migración: no cuenta como «ya hay usuarios».
        if (usuarios.countByUsernameNot(CUENTA_DE_PRECIOS) > 0) {
            return;
        }
        Rol admin = roles.findByCodigo("ADMIN")
                .orElseThrow(() -> new IllegalStateException("Falta el rol ADMIN: ¿se aplicó la migración V1?"));
        usuarios.save(new Usuario(username, null, passwordEncoder.encode(password), admin));
        log.info("Se creó el administrador inicial '{}'", username);
        if (CLAVE_DE_DESARROLLO.equals(password)) {
            log.warn("El administrador usa la contraseña de desarrollo. Define GRIFO_ADMIN_PASSWORD fuera de local.");
        }
    }
}
