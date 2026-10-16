package pe.edu.tecsup.grifo.producto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.producto.dto.PrecioResponse;
import pe.edu.tecsup.grifo.producto.dto.ProductoActualizacion;
import pe.edu.tecsup.grifo.producto.dto.ProductoRequest;
import pe.edu.tecsup.grifo.producto.dto.ProductoResponse;

/** Productos y su precio vigente (GRIFO-24). */
@Service
public class ProductoService {

    private final ProductoRepository productos;
    private final PrecioProductoRepository precios;

    public ProductoService(ProductoRepository productos, PrecioProductoRepository precios) {
        this.productos = productos;
        this.precios = precios;
    }

    @Transactional(readOnly = true)
    public List<ProductoResponse> listar(String tipo, boolean soloActivos) {
        List<Producto> lista = productos.findAll().stream()
                .filter(p -> tipo == null || p.getTipo().equalsIgnoreCase(tipo))
                .filter(p -> !soloActivos || p.estaActivo())
                .sorted(Comparator.comparing(Producto::getNombre))
                .toList();
        Map<Integer, PrecioProducto> vigentes = precios
                .findByProductoIdInAndVigenteHastaIsNull(lista.stream().map(Producto::getId).toList())
                .stream()
                .collect(Collectors.toMap(p -> p.getProducto().getId(), Function.identity()));
        return lista.stream().map(p -> ProductoResponse.de(p, vigentes.get(p.getId()))).toList();
    }

    @Transactional(readOnly = true)
    public ProductoResponse buscar(Integer id) {
        Producto producto = obtener(id);
        return ProductoResponse.de(producto, precioVigente(id));
    }

    @Transactional
    public ProductoResponse crear(ProductoRequest solicitud, Integer usuarioId) {
        String codigo = solicitud.codigo().trim().toUpperCase();
        if (productos.existsByCodigo(codigo)) {
            throw new DatoDuplicadoException("Ya existe un producto con el código " + codigo);
        }
        Producto producto = productos.save(new Producto(codigo, solicitud.nombre().trim(),
                solicitud.tipo(), solicitud.unidad()));

        PrecioProducto vigente = null;
        if (solicitud.precio() != null) {
            vigente = precios.save(new PrecioProducto(producto, solicitud.precio(), Fechas.ahora(), usuarioId));
        }
        return ProductoResponse.de(producto, vigente);
    }

    @Transactional
    public ProductoResponse actualizar(Integer id, ProductoActualizacion cambios) {
        Producto producto = obtener(id);
        producto.renombrar(cambios.nombre().trim());
        producto.cambiarActivo(cambios.activo());
        return ProductoResponse.de(producto, precioVigente(id));
    }

    /**
     * Cambia el precio: el vigente se cierra y el nuevo empieza a regir en el mismo instante.
     * Así el historial no tiene huecos y siempre hay un solo precio vigente.
     */
    @Transactional
    public ProductoResponse cambiarPrecio(Integer id, BigDecimal nuevoPrecio, Integer usuarioId) {
        Producto producto = obtener(id);
        OffsetDateTime momento = Fechas.ahora();

        PrecioProducto anterior = precioVigente(id);
        if (anterior != null) {
            anterior.cerrar(momento);
            // Hibernate inserta antes de actualizar al hacer flush. Sin este flush, el precio nuevo
            // se insertaría con el anterior todavía vigente y violaría ux_precio_vigente.
            precios.saveAndFlush(anterior);
        }
        PrecioProducto nuevo = precios.save(new PrecioProducto(producto, nuevoPrecio, momento, usuarioId));
        return ProductoResponse.de(producto, nuevo);
    }

    @Transactional(readOnly = true)
    public List<PrecioResponse> historial(Integer id) {
        obtener(id);
        return precios.findByProductoIdOrderByVigenteDesdeDesc(id).stream().map(PrecioResponse::de).toList();
    }

    private Producto obtener(Integer id) {
        return productos.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el producto " + id));
    }

    private PrecioProducto precioVigente(Integer productoId) {
        return precios.findByProductoIdAndVigenteHastaIsNull(productoId).orElse(null);
    }
}
