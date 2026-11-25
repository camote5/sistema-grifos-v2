package pe.edu.tecsup.grifo.precios.salida;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface EventoSalidaRepository extends JpaRepository<EventoSalida, Long> {

    /** Los que faltan por enviar y cuya espera ya pasó, en orden de versión. */
    @Query("select e from EventoSalida e where e.enviadoEn is null "
            + "and (e.proximoIntento is null or e.proximoIntento <= :ahora) order by e.version, e.id")
    List<EventoSalida> pendientes(@Param("ahora") OffsetDateTime ahora);

    /** Un aviso con la versión N cubre todo lo anterior: la API pide todo lo nuevo. */
    @Modifying
    @Query("update EventoSalida e set e.enviadoEn = :ahora where e.enviadoEn is null and e.version <= :version")
    int marcarEnviadosHasta(@Param("version") long version, @Param("ahora") OffsetDateTime ahora);
}
