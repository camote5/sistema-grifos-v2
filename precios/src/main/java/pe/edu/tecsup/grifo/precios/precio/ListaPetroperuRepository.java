package pe.edu.tecsup.grifo.precios.precio;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ListaPetroperuRepository extends JpaRepository<ListaPetroperu, Long> {

    boolean existsByUrl(String url);

    Optional<ListaPetroperu> findByUrl(String url);

    boolean existsByHuellaAndIdNot(String huella, Long id);

    /** Las listas leídas con vigencia entre dos momentos: sirve para saber si una lista fue reemplazada. */
    java.util.List<ListaPetroperu> findByEstadoAndVigenteDesdeBetween(String estado, java.time.OffsetDateTime desde,
            java.time.OffsetDateTime hasta);

    /** Las leídas con vigencia desde un momento (la que rige y las futuras), de la más antigua a la más nueva. */
    java.util.List<ListaPetroperu> findByEstadoAndVigenteDesdeGreaterThanEqualOrderByVigenteDesdeAscIdAsc(
            String estado, java.time.OffsetDateTime desde);

    Optional<ListaPetroperu> findByHuella(String huella);

    /** Las leídas cuya vigencia ya llegó (para elegir la que rige con un criterio único). */
    java.util.List<ListaPetroperu> findByEstadoAndVigenteDesdeLessThanEqual(String estado,
            java.time.OffsetDateTime ahora);

    /** La lista leída más reciente por vigencia (y por orden de llegada si coinciden). */
    Optional<ListaPetroperu> findFirstByEstadoOrderByVigenteDesdeDescIdDesc(String estado);

    /** La lista leída más reciente cuya vigencia ya llegó. */
    Optional<ListaPetroperu> findFirstByEstadoAndVigenteDesdeLessThanEqualOrderByVigenteDesdeDescIdDesc(
            String estado, java.time.OffsetDateTime ahora);

    /** La lista leída inmediatamente anterior a una vigencia dada. */
    Optional<ListaPetroperu> findFirstByEstadoAndIdNotAndVigenteDesdeLessThanEqualOrderByVigenteDesdeDescIdDesc(
            String estado, Long id, java.time.OffsetDateTime vigenteDesde);
}
