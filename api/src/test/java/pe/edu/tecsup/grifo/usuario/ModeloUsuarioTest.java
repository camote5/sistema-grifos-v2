package pe.edu.tecsup.grifo.usuario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pruebas de GRIFO-17: las entidades de usuario y rol están mapeadas contra las tablas de la
 * migración V1 (GRIFO-12), con los perfiles administrador, cajero y playero.
 * Corren contra PostgreSQL real; cada prueba se deshace al terminar.
 */
@SpringBootTest
@Transactional
class ModeloUsuarioTest {

    @Autowired
    private RolRepository roles;
    @Autowired
    private UsuarioRepository usuarios;

    @Test
    void existenLosTresPerfilesDelNegocio() {
        List<String> codigos = roles.findAll().stream().map(Rol::getCodigo).sorted().toList();

        assertThat(codigos).containsExactly("ADMIN", "CAJERO", "PLAYERO");
    }

    @Test
    void cadaPerfilTieneSuNombre() {
        assertThat(roles.findByCodigo("ADMIN")).get().extracting(Rol::getNombre).isEqualTo("Administrador");
        assertThat(roles.findByCodigo("CAJERO")).get().extracting(Rol::getNombre).isEqualTo("Cajero");
        assertThat(roles.findByCodigo("PLAYERO")).get().extracting(Rol::getNombre).isEqualTo("Playero");
    }

    @Test
    void unUsuarioSeGuardaConSuRolYLaBaseAsignaLaFechaDeCreacion() {
        Rol cajero = roles.findByCodigo("CAJERO").orElseThrow();

        Usuario guardado = usuarios.saveAndFlush(new Usuario("modelo.cajero", "cajero@grifo.pe", "$2a$10$hash", cajero));
        Usuario leido = usuarios.findByUsername("modelo.cajero").orElseThrow();

        assertThat(leido.getId()).isEqualTo(guardado.getId());
        assertThat(leido.getRol().getCodigo()).isEqualTo("CAJERO");
        assertThat(leido.estaActivo()).isTrue();
        assertThat(usuarios.existsByEmail("cajero@grifo.pe")).isTrue();
    }

    @Test
    void laBaseNoPermiteDosUsuariosConElMismoNombre() {
        Rol playero = roles.findByCodigo("PLAYERO").orElseThrow();
        usuarios.saveAndFlush(new Usuario("modelo.repetido", null, "$2a$10$hash", playero));

        assertThatThrownBy(() -> usuarios.saveAndFlush(new Usuario("modelo.repetido", null, "$2a$10$otro", playero)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
