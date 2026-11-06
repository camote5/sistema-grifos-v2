package pe.edu.tecsup.grifo.credito;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface UnidadClienteRepository extends JpaRepository<UnidadCliente, Integer> {

    @Query("SELECT u FROM UnidadCliente u WHERE u.cliente.id = :clienteId ORDER BY u.placa")
    List<UnidadCliente> deCliente(Integer clienteId);

    @Query("SELECT u FROM UnidadCliente u WHERE u.cliente.id = :clienteId AND u.placa = :placa")
    Optional<UnidadCliente> porPlaca(Integer clienteId, String placa);
}
