package pe.edu.tecsup.grifo.cliente;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteActualizacion;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteRequest;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteResponse;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.DocumentoConsultado;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Ruc;
import pe.edu.tecsup.grifo.facturacion.DocumentoCliente;

/** Clientes con crédito: el administrador los gestiona; el operador los busca al vender. */
@Service
public class ClienteService {

    private final ClienteRepository clientes;
    private final JdbcTemplate jdbc;

    public ClienteService(ClienteRepository clientes, JdbcTemplate jdbc) {
        this.clientes = clientes;
        this.jdbc = jdbc;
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

    /**
     * Autocompletar del cliente en la terminal. 11 dígitos es RUC; 8, DNI. Primero se busca un
     * cliente registrado y luego el último comprobante emitido a ese documento.
     */
    @Transactional(readOnly = true)
    public DocumentoConsultado porDocumento(String numero) {
        String limpio = numero == null ? "" : numero.trim();
        DocumentoCliente tipo = limpio.length() == 11 ? DocumentoCliente.RUC
                : limpio.matches("^\\d{8}$") ? DocumentoCliente.DNI : DocumentoCliente.CE;
        boolean valido;
        try {
            tipo.validar(limpio);
            valido = true;
        } catch (ReglaDeNegocioException e) {
            valido = false;
        }
        if (!valido) {
            return new DocumentoConsultado(tipo.name(), limpio, false, null, null, null, null, null);
        }
        if (tipo == DocumentoCliente.RUC) {
            var cliente = clientes.findByRuc(limpio).filter(Cliente::estaActivo);
            if (cliente.isPresent()) {
                Cliente c = cliente.get();
                return new DocumentoConsultado(tipo.name(), limpio, true, c.getRazonSocial(), c.getDireccion(),
                        "CLIENTE", c.getId(), c.disponible());
            }
        }
        return jdbc.query("""
                        SELECT cliente_nombre, cliente_direccion FROM comprobante
                        WHERE cliente_num_doc = ? AND cliente_nombre IS NOT NULL
                        ORDER BY fecha_emision DESC LIMIT 1""",
                        (rs, i) -> new DocumentoConsultado(tipo.name(), limpio, true, rs.getString("cliente_nombre"),
                                rs.getString("cliente_direccion"), "COMPROBANTE", null, null), limpio)
                .stream().findFirst()
                .orElse(new DocumentoConsultado(tipo.name(), limpio, true, null, null, null, null, null));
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
