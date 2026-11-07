package pe.edu.tecsup.grifo.credito;

import org.springframework.data.jpa.repository.JpaRepository;

public interface CorteCreditoRepository extends JpaRepository<CorteCredito, java.time.LocalDate> {
}
