package pe.edu.tecsup.grifo.precios.precio;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ListaPetroperuRepository extends JpaRepository<ListaPetroperu, Long> {

    boolean existsByUrl(String url);

    boolean existsByHuella(String huella);

    /** La lista leída más reciente por vigencia (y por orden de llegada si coinciden). */
    Optional<ListaPetroperu> findFirstByEstadoOrderByVigenteDesdeDescIdDesc(String estado);

    /** La lista leída más reciente cuya vigencia ya llegó. */
    Optional<ListaPetroperu> findFirstByEstadoAndVigenteDesdeLessThanEqualOrderByVigenteDesdeDescIdDesc(
            String estado, java.time.OffsetDateTime ahora);

    /** La lista leída inmediatamente anterior a una vigencia dada. */
    Optional<ListaPetroperu> findFirstByEstadoAndIdNotAndVigenteDesdeLessThanEqualOrderByVigenteDesdeDescIdDesc(
            String estado, Long id, java.time.OffsetDateTime vigenteDesde);
}
