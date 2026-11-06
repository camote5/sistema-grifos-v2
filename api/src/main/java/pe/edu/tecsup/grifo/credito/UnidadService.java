package pe.edu.tecsup.grifo.credito;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.cliente.ClienteRepository;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.UnidadRequest;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.UnidadResponse;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.producto.ProductoRepository;

/** Padrón de unidades autorizadas de cada empresa con línea de crédito (capas 1 y 2). */
@Service
public class UnidadService {

    private final UnidadClienteRepository unidades;
    private final ClienteRepository clientes;
    private final ProductoRepository productos;

    public UnidadService(UnidadClienteRepository unidades, ClienteRepository clientes, ProductoRepository productos) {
        this.unidades = unidades;
        this.clientes = clientes;
        this.productos = productos;
    }

    @Transactional(readOnly = true)
    public List<UnidadResponse> listar(Integer clienteId) {
        return unidades.deCliente(cliente(clienteId).getId()).stream().map(UnidadResponse::de).toList();
    }

    @Transactional
    public UnidadResponse crear(Integer clienteId, UnidadRequest datos) {
        Cliente cliente = cliente(clienteId);
        String placa = Placas.normalizar(datos.placa());
        if (unidades.porPlaca(cliente.getId(), placa).isPresent()) {
            throw new DatoDuplicadoException("La placa " + placa + " ya está en el padrón de "
                    + cliente.getRazonSocial());
        }
        UnidadCliente unidad = new UnidadCliente(cliente, placa, vacioANulo(datos.descripcion()),
                datos.topePorCarga(), datos.topePorDia());
        unidad.actualizar(placa, vacioANulo(datos.descripcion()), datos.topePorCarga(), datos.topePorDia(),
                permitidos(datos.productos()), datos.activa() == null || datos.activa());
        return UnidadResponse.de(unidades.save(unidad));
    }

    @Transactional
    public UnidadResponse actualizar(Integer clienteId, Integer unidadId, UnidadRequest datos) {
        UnidadCliente unidad = unidades.findById(unidadId)
                .filter(u -> u.getCliente().getId().equals(clienteId))
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la unidad " + unidadId));
        String placa = Placas.normalizar(datos.placa());
        unidades.porPlaca(clienteId, placa).filter(otra -> !otra.getId().equals(unidadId)).ifPresent(otra -> {
            throw new DatoDuplicadoException("La placa " + placa + " ya está en el padrón");
        });
        unidad.actualizar(placa, vacioANulo(datos.descripcion()), datos.topePorCarga(), datos.topePorDia(),
                permitidos(datos.productos()), datos.activa() == null || datos.activa());
        return UnidadResponse.de(unidad);
    }

    /** La unidad activa de esa empresa con la que se vende; si no lo es, la venta no procede. */
    @Transactional(readOnly = true)
    public UnidadCliente paraVender(Cliente cliente, Integer unidadId) {
        return unidades.findById(unidadId)
                .filter(u -> u.getCliente().getId().equals(cliente.getId()) && u.estaActiva())
                .orElseThrow(() -> new ReglaDeNegocioException("La placa no está autorizada para el crédito de "
                        + cliente.getRazonSocial()));
    }

    private Cliente cliente(Integer id) {
        return clientes.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe el cliente " + id));
    }

    private Set<Producto> permitidos(List<Integer> ids) {
        Set<Producto> resultado = new HashSet<>();
        for (Integer id : ids == null ? List.<Integer>of() : ids) {
            resultado.add(productos.findById(id)
                    .orElseThrow(() -> new ReglaDeNegocioException("No existe el combustible " + id)));
        }
        return resultado;
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }
}
