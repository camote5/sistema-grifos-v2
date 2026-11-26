package pe.edu.tecsup.grifo.producto;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ProductoRepository extends JpaRepository<Producto, Integer> {

    boolean existsByCodigo(String codigo);

    Optional<Producto> findByCodigo(String codigo);

    Optional<Producto> findByCombustibleClave(String clave);

    Optional<Producto> findByTipoAndLetraRamal(String tipo, String letraRamal);
}
