package pe.edu.tecsup.grifo.precios.precio;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SenalRepository extends JpaRepository<Senal, Long> {

    Optional<Senal> findFirstByTipoOrderByLeidaEnDescIdDesc(String tipo);
}
