package pe.edu.tecsup.grifo.usuario;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface UsuarioRepository extends JpaRepository<Usuario, Integer> {

    Optional<Usuario> findByUsername(String username);

    boolean existsByUsername(String username);

    long countByUsernameNot(String username);

    boolean existsByEmail(String email);

    boolean existsByEmailAndIdNot(String email, Integer id);

    Optional<Usuario> findByTrabajadorId(Integer trabajadorId);

    /** Debe quedar al menos uno: sin administrador activo nadie podría gestionar el sistema. */
    @Query("SELECT count(u) FROM Usuario u WHERE u.rol.codigo = 'ADMIN' AND u.activo")
    long contarAdministradoresActivos();

    /** Los operadores activos con PIN: los que aparecen en la pantalla de ingreso de una terminal. */
    @Query("SELECT u FROM Usuario u LEFT JOIN FETCH u.trabajador "
            + "WHERE u.rol.codigo = 'OPERADOR' AND u.activo AND u.pinHash IS NOT NULL")
    List<Usuario> operadoresConPin();

    /**
     * Bloquea la cuenta mientras se abre su sesión (4.14): dos ingresos a la vez de la misma cuenta
     * se atienden uno tras otro, y el segundo ve la sesión del primero.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM Usuario u WHERE u.id = :id")
    Optional<Usuario> bloquear(Integer id);

    /** Los operadores activos con trabajador: el personal cuyas horas se controlan (4.14). */
    @Query("SELECT u FROM Usuario u JOIN FETCH u.trabajador t "
            + "WHERE u.rol.codigo = 'OPERADOR' AND u.activo AND t.activo ORDER BY t.apellidos, t.nombres")
    List<Usuario> personalConHorario();
}
