package pe.edu.tecsup.grifo.cliente;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteActualizacion;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteRequest;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteResponse;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Ruc;

/** Clientes con crédito: el administrador los gestiona; el operador los busca al vender. */
@Service
public class ClienteService {

    private final ClienteRepository clientes;

    public ClienteService(ClienteRepository clientes) {
        this.clientes = clientes;
    }

    /** Busca por RUC o razón social (q opcional). */
    @Transactional(readOnly = true)
    public List<ClienteResponse> listar(String q) {
        String filtro = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        return clientes.findAll().stream()
                .filter(c -> filtro.isEmpty() || c.getRuc().startsWith(filtro)
                        || c.getRazonSocial().toLowerCase(Locale.ROOT).contains(filtro))
                .sorted(Comparator.comparing(Cliente::getRazonSocial))
                .map(ClienteResponse::de)
                .toList();
    }

    @Transactional(readOnly = true)
    public ClienteResponse buscar(Integer id) {
        return ClienteResponse.de(obtener(id));
    }

    @Transactional
    public ClienteResponse crear(ClienteRequest datos) {
        if (!Ruc.esValido(datos.ruc())) {
            throw new ReglaDeNegocioException("El RUC " + datos.ruc() + " no es válido");
        }
        if (clientes.existsByRuc(datos.ruc())) {
            throw new DatoDuplicadoException("Ya existe un cliente con el RUC " + datos.ruc());
        }
        return ClienteResponse.de(clientes.save(new Cliente(datos.ruc(), datos.razonSocial().trim(),
                vacioANulo(datos.direccion()), vacioANulo(datos.telefono()), vacioANulo(datos.email()),
                datos.limiteCredito())));
    }

    @Transactional
    public ClienteResponse actualizar(Integer id, ClienteActualizacion cambios) {
        Cliente cliente = obtener(id);
        cliente.actualizar(cambios.razonSocial().trim(), vacioANulo(cambios.direccion()),
                vacioANulo(cambios.telefono()), vacioANulo(cambios.email()), cambios.limiteCredito(), cambios.activo());
        return ClienteResponse.de(cliente);
    }

    private Cliente obtener(Integer id) {
        return clientes.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe el cliente " + id));
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }
}
