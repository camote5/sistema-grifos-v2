package pe.edu.tecsup.grifo.trabajador;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface TrabajadorRepository extends JpaRepository<Trabajador, Integer> {

    /** El trabajador vinculado a un usuario, si lo tiene. */
    @Query("SELECT t FROM Trabajador t WHERE t.id = (SELECT u.trabajadorId FROM Usuario u WHERE u.id = :usuarioId)")
    Optional<Trabajador> buscarPorUsuario(Integer usuarioId);

    boolean existsByDni(String dni);
}
