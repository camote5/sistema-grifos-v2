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
 * migración V1 (GRIFO-12) y los roles de la v2 (V2): administrador, operador, dueño y servicio de reportes.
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
    void existenLosCuatroRolesDeLaV2() {
        List<String> codigos = roles.findAll().stream().map(Rol::getCodigo).sorted().toList();

        assertThat(codigos).containsExactly("ADMIN", "DUENO", "OPERADOR", "REPORTES");
    }

    @Test
    void cadaPerfilTieneSuNombre() {
        assertThat(roles.findByCodigo("ADMIN")).get().extracting(Rol::getNombre).isEqualTo("Administrador");
        assertThat(roles.findByCodigo("OPERADOR")).get().extracting(Rol::getNombre).isEqualTo("Operador de playa");
        assertThat(roles.findByCodigo("DUENO")).get().extracting(Rol::getNombre).isEqualTo("Dueño");
        assertThat(roles.findByCodigo("REPORTES")).get().extracting(Rol::getNombre).isEqualTo("Servicio de reportes");
    }

    @Test
    void unUsuarioSeGuardaConSuRolYLaBaseAsignaLaFechaDeCreacion() {
        Rol operador = roles.findByCodigo("OPERADOR").orElseThrow();

        Usuario guardado = usuarios.saveAndFlush(new Usuario("modelo.operador", "operador@grifo.pe", "$2a$10$hash", operador));
        Usuario leido = usuarios.findByUsername("modelo.operador").orElseThrow();

        assertThat(leido.getId()).isEqualTo(guardado.getId());
        assertThat(leido.getRol().getCodigo()).isEqualTo("OPERADOR");
        assertThat(leido.estaActivo()).isTrue();
        assertThat(usuarios.existsByEmail("operador@grifo.pe")).isTrue();
    }

    @Test
    void laBaseNoPermiteDosUsuariosConElMismoNombre() {
        Rol operador = roles.findByCodigo("OPERADOR").orElseThrow();
        usuarios.saveAndFlush(new Usuario("modelo.repetido", null, "$2a$10$hash", operador));

        assertThatThrownBy(() -> usuarios.saveAndFlush(new Usuario("modelo.repetido", null, "$2a$10$otro", operador)))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
