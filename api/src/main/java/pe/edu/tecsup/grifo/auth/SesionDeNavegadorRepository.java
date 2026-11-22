package pe.edu.tecsup.grifo.auth;

import jakarta.persistence.LockModeType;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface SesionDeNavegadorRepository extends JpaRepository<SesionDeNavegador, Long> {

    /** La cookie por el hash de su valor, bloqueada: dos renovaciones con la misma no pasan las dos. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM SesionDeNavegador s WHERE s.tokenHash = :tokenHash")
    Optional<SesionDeNavegador> paraRotar(String tokenHash);

    Optional<SesionDeNavegador> findByTokenHash(String tokenHash);

    /** La sesión de terminal ya tuvo alguna familia, vigente o no (revocada, vencida o gastada). */
    boolean existsBySesionTerminalId(Long sesionId);

    /** Bloquea la sesión de terminal: dos aperturas a la vez no crean dos familias. */
    @Query(value = "SELECT id FROM sesion_terminal WHERE id = :sesionId FOR UPDATE", nativeQuery = true)
    Long bloquearSesionTerminal(Long sesionId);

    /** Alguna cookie de la familia está revocada: la familia entera ya no sirve. */
    boolean existsByFamiliaAndRevocadoEnIsNotNull(UUID familia);

    /** Cierra la sesión de terminal de una familia revocada por reuso, si sigue abierta (V28). */
    @Modifying
    @Query("""
            UPDATE SesionTerminal st SET st.fin = :ahora, st.motivoFin = :motivo
            WHERE st.id = :sesionId AND st.fin IS NULL""")
    int cerrarSesionTerminal(Long sesionId, OffsetDateTime ahora, String motivo);

    @Modifying
    @Query("UPDATE SesionDeNavegador s SET s.revocadoEn = :ahora WHERE s.familia = :familia AND s.revocadoEn IS NULL")
    int revocarFamilia(UUID familia, OffsetDateTime ahora);

    @Modifying
    @Query("""
            UPDATE SesionDeNavegador s SET s.revocadoEn = :ahora
            WHERE s.usuario.id = :usuarioId AND s.revocadoEn IS NULL""")
    int revocarDeUsuario(Integer usuarioId, OffsetDateTime ahora);

    /** Filtra también por el usuario de la sesión para usar el índice de las vigentes por usuario. */
    @Modifying
    @Query("""
            UPDATE SesionDeNavegador s SET s.revocadoEn = :ahora
            WHERE s.sesionTerminal.id = :sesionId AND s.revocadoEn IS NULL
              AND s.usuario.id = (SELECT st.usuario.id FROM SesionTerminal st WHERE st.id = :sesionId)""")
    int revocarDeSesionTerminal(Long sesionId, OffsetDateTime ahora);
}
