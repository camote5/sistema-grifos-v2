package pe.edu.tecsup.grifo.precios.precio;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SedeRepository extends JpaRepository<Sede, Long> {

    Optional<Sede> findByCodigo(String codigo);

    /** Sedes activas con su fila bloqueada (SELECT … FOR UPDATE), siempre en el mismo orden para no abrazarse. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Sede s where s.activa = true order by s.id")
    List<Sede> activasBloqueadas();

    /** Todas las sedes bloqueadas en el mismo orden (id): quien cambia una sede toma primero todas, así no se abraza. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Sede s order by s.id")
    List<Sede> todasBloqueadas();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from Sede s where s.codigo = :codigo")
    Optional<Sede> bloquearPorCodigo(@Param("codigo") String codigo);
}
