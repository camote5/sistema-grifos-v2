package pe.edu.tecsup.grifo.estacion;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EmpresaRepository extends JpaRepository<Empresa, Short> {

    default Optional<Empresa> unica() {
        return findById(Empresa.ID);
    }
}
