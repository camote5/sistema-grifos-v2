package pe.edu.tecsup.grifo.producto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.aviso.EventosDeOperacion;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.OperacionBloqueadaException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.correccion.Correcciones;
import pe.edu.tecsup.grifo.correccion.HistorialConfiguracion;
import pe.edu.tecsup.grifo.producto.dto.PrecioResponse;
import pe.edu.tecsup.grifo.producto.dto.ProductoActualizacion;
import pe.edu.tecsup.grifo.producto.dto.ProductoRequest;
import pe.edu.tecsup.grifo.producto.dto.ProductoResponse;

/** Productos y su precio vigente (GRIFO-24). */
@Service
public class ProductoService {

    private final ProductoRepository productos;
    private final PrecioProductoRepository precios;
    private final Correcciones correcciones;
    private final HistorialConfiguracion historial;
    private final ApplicationEventPublisher eventos;
    /** Con ms-precios configurado, los precios los publica él: el cambio manual se cierra. */
    private final boolean preciosDeMsPrecios;

    public ProductoService(ProductoRepository productos, PrecioProductoRepository precios, Correcciones correcciones,
            HistorialConfiguracion historial, ApplicationEventPublisher eventos,
            @Value("${grifo.precios.url:}") String urlDePrecios) {
        this.preciosDeMsPrecios = urlDePrecios != null && !urlDePrecios.isBlank();
        this.productos = productos;
        this.precios = precios;
        this.correcciones = correcciones;
        this.historial = historial;
        this.eventos = eventos;
    }

    @Transactional(readOnly = true)
    public List<ProductoResponse> listar(String tipo, boolean soloActivos) {
        List<Producto> lista = productos.findAll().stream()
                .filter(p -> tipo == null || p.getTipo().equalsIgnoreCase(tipo))
                .filter(p -> !soloActivos || p.estaActivo())
                .sorted(Comparator.comparing(Producto::getNombre))
                .toList();
        Map<Integer, PrecioProducto> vigentes = precios
                .findByProductoIdInAndEstacionIdIsNullAndVigenteHastaIsNull(lista.stream().map(Producto::getId).toList())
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
        String letra = "COMBUSTIBLE".equals(solicitud.tipo()) ? solicitud.letraRamal() : null;
        if (letra != null) {
            productos.findByTipoAndLetraRamal("COMBUSTIBLE", letra).ifPresent(otro -> {
                throw new DatoDuplicadoException("La letra " + letra + " ya es de los ramales de " + otro.getNombre());
            });
        }
        Producto producto = new Producto(codigo, solicitud.nombre().trim(), solicitud.tipo(), solicitud.unidad());
        producto.asignarLetraRamal(letra);
        producto = productos.save(producto);

        PrecioProducto vigente = null;
        if (solicitud.precio() != null) {
            vigente = precios.save(new PrecioProducto(producto, solicitud.precio(), Fechas.ahora(), usuarioId));
        }
        historial.registrar(usuarioId, PRODUCTO, producto.getId(), HistorialConfiguracion.CREAR,
                "Producto " + codigo + " registrado", null, datos(producto));
        return ProductoResponse.de(producto, vigente);
    }

    @Transactional
    public ProductoResponse actualizar(Integer id, ProductoActualizacion cambios, Integer usuarioId) {
        Producto producto = obtener(id);
        Map<String, Object> antes = datos(producto);
        String codigo = cambios.codigo() == null ? producto.getCodigo() : cambios.codigo().trim().toUpperCase();
        String unidad = cambios.unidad() == null ? producto.getUnidad() : cambios.unidad();
        String nombre = cambios.nombre().trim();
        if (!codigo.equals(producto.getCodigo()) || !unidad.equals(producto.getUnidad())
                || !nombre.equals(producto.getNombre())) {
            correcciones.puedeModificarProducto(id, "El producto " + producto.getCodigo(), producto.getCreadoEn());
            if (!codigo.equals(producto.getCodigo()) && productos.existsByCodigo(codigo)) {
                throw new DatoDuplicadoException("Ya existe un producto con el código " + codigo);
            }
            producto.corregir(codigo, unidad);
            producto.renombrar(nombre);
        }
        producto.cambiarActivo(cambios.activo());
        historial.registrarSiCambio(usuarioId, PRODUCTO, id, "Producto " + codigo + " modificado", antes,
                datos(producto));
        return ProductoResponse.de(producto, precioVigente(id));
    }

    /** Solo un producto recién registrado, sin movimientos ni tanques; su historial de precios se va con él (4.11). */
    @Transactional
    public void eliminar(Integer id, Integer usuarioId) {
        Producto producto = obtener(id);
        correcciones.puedeEliminarProducto(id, "El producto " + producto.getCodigo(), producto.getCreadoEn());
        historial.registrar(usuarioId, PRODUCTO, id, HistorialConfiguracion.ELIMINAR,
                "Producto " + producto.getCodigo() + " eliminado", datos(producto), null);
        precios.deleteAll(precios.findByProductoIdOrderByVigenteDesdeDesc(id));
        productos.delete(producto);
    }

    private static final String PRODUCTO = "PRODUCTO";

    private static Map<String, Object> datos(Producto p) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("codigo", p.getCodigo());
        d.put("nombre", p.getNombre());
        d.put("tipo", p.getTipo());
        d.put("unidad", p.getUnidad());
        d.put("activo", p.estaActivo());
        return d;
    }

    /**
     * Cambia el precio: el vigente se cierra y el nuevo empieza a regir en el mismo instante.
     * Así el historial no tiene huecos y siempre hay un solo precio vigente.
     */
    @Transactional
    public ProductoResponse cambiarPrecio(Integer id, BigDecimal nuevoPrecio, Integer usuarioId) {
        if (preciosDeMsPrecios) {
            throw new OperacionBloqueadaException("Los precios los publica ms-precios");
        }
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
        eventos.publishEvent(new EventosDeOperacion.PrecioCambiado(producto.getId(), nuevoPrecio, null));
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
        return precios.findByProductoIdAndEstacionIdIsNullAndVigenteHastaIsNull(productoId).orElse(null);
    }
}
