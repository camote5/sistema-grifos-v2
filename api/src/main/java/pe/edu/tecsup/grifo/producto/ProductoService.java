package pe.edu.tecsup.grifo.producto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pe.edu.tecsup.grifo.aviso.EventosDeOperacion;
import pe.edu.tecsup.grifo.comun.CampoObligatorioException;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.OperacionBloqueadaException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.correccion.Correcciones;
import pe.edu.tecsup.grifo.correccion.HistorialConfiguracion;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.estacion.ModoCelda;
import pe.edu.tecsup.grifo.novedad.HechosParaNovedad;
import pe.edu.tecsup.grifo.producto.dto.PrecioPorEstacionResponse;
import pe.edu.tecsup.grifo.producto.dto.PrecioResponse;
import pe.edu.tecsup.grifo.producto.dto.ProductoActualizacion;
import pe.edu.tecsup.grifo.producto.dto.ProductoRequest;
import pe.edu.tecsup.grifo.producto.dto.ProductoResponse;

/** Productos y su precio vigente (GRIFO-24). */
@Service
public class ProductoService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ProductoService.class);

    private final ProductoRepository productos;
    private final PrecioProductoRepository precios;
    private final Correcciones correcciones;
    private final HistorialConfiguracion historial;
    private final ApplicationEventPublisher eventos;
    private final ModoCelda celda;
    private final EstacionRepository estaciones;
    private final CatalogoDeCombustibles catalogo;
    /** Con ms-precios activo (el mismo criterio del sincronizador: URL y clave), los precios los publica él. */
    private final ClientePrecios clientePrecios;
    private final SincronizadorDePrecios sincronizador;

    public ProductoService(ProductoRepository productos, PrecioProductoRepository precios, Correcciones correcciones,
            HistorialConfiguracion historial, ApplicationEventPublisher eventos, EstacionRepository estaciones,
            CatalogoDeCombustibles catalogo, ClientePrecios clientePrecios,
            SincronizadorDePrecios sincronizador, ModoCelda celda) {
        this.celda = celda;
        this.estaciones = estaciones;
        this.catalogo = catalogo;
        this.clientePrecios = clientePrecios;
        this.sincronizador = sincronizador;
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
        List<Integer> ids = lista.stream().map(Producto::getId).toList();
        // En modo celda, el precio que cobra la sede (el suyo o, si no tiene, el de la empresa): la misma regla de la
        // terminal. Sin modo celda, el de toda la empresa.
        Map<Integer, PrecioProducto> vigentes = estacionDeLaCelda()
                .map(estacion -> precios.vigentesDeEstacion(ids, estacion))
                .orElseGet(() -> precios.findByProductoIdInAndEstacionIdIsNullAndVigenteHastaIsNull(ids))
                .stream().collect(Collectors.toMap(p -> p.getProducto().getId(), Function.identity()));
        Map<String, String> nombresCortos = catalogo.nombresCortos();
        return lista.stream().map(p -> ProductoResponse.de(p, vigentes.get(p.getId()),
                nombresCortos.get(p.getCombustibleClave()))).toList();
    }

    @Transactional(readOnly = true)
    public ProductoResponse buscar(Integer id) {
        Producto producto = obtener(id);
        return respuesta(producto, precioQueSeCobra(id));
    }

    @Transactional
    public ProductoResponse crear(ProductoRequest solicitud, Integer usuarioId) {
        Producto producto;
        if ("COMBUSTIBLE".equals(solicitud.tipo())) {
            // Código, nombre, unidad y letra salen del catálogo: lo que llegue en el cuerpo se ignora.
            producto = catalogo.habilitar(solicitud.combustible());
        } else {
            String codigo = solicitud.codigo().trim().toUpperCase();
            if (productos.existsByCodigo(codigo)) {
                throw new DatoDuplicadoException("Ya existe un producto con el código " + codigo);
            }
            producto = productos.save(new Producto(codigo, solicitud.nombre().trim(), solicitud.tipo(),
                    solicitud.unidad()));
        }

        PrecioProducto vigente = null;
        // Con ms-precios activo, él publica los precios: el del cuerpo se ignora.
        if (solicitud.precio() != null && !("COMBUSTIBLE".equals(solicitud.tipo()) && clientePrecios.activo())) {
            vigente = precios.save(new PrecioProducto(producto, solicitud.precio(), Fechas.ahora(), usuarioId));
        }
        historial.registrar(usuarioId, PRODUCTO, producto.getId(), HistorialConfiguracion.CREAR,
                "Producto " + producto.getCodigo() + " registrado", null, datos(producto));
        if ("COMBUSTIBLE".equals(solicitud.tipo()) && clientePrecios.activo()) {
            reconciliarDespuesDelCommit();
        }
        return respuesta(producto, vigente);
    }

    /**
     * Pide a ms-precios el precio del combustible recién habilitado sin esperar al ciclo programado. Corre ya
     * confirmada la transacción y en segundo plano: un ms-precios lento o caído no demora ni deshace el alta, y la
     * llamada remota no retiene ninguna conexión. Cualquier error solo se registra; el sincronizador periódico
     * lo recuperará.
     */
    private void reconciliarDespuesDelCommit() {
        Runnable pedir = () -> {
            try {
                sincronizador.reconciliarEnSegundoPlano();
            } catch (RuntimeException e) {
                log.warn("No se pudo pedir a ms-precios el precio del combustible recién habilitado: {}", e.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    pedir.run();
                }
            });
        } else {
            pedir.run();
        }
    }

    @Transactional
    public ProductoResponse actualizar(Integer id, ProductoActualizacion cambios, Integer usuarioId) {
        Producto producto = obtener(id);
        Map<String, Object> antes = datos(producto);
        String clave = cambios.combustible() == null || cambios.combustible().isBlank() ? null
                : cambios.combustible().trim();
        if (clave != null && !"COMBUSTIBLE".equals(producto.getTipo())) {
            throw new CampoObligatorioException("combustible", "Un producto de tienda no lleva combustible del catálogo");
        }
        boolean recienEnlazado = clave != null && producto.getCombustibleClave() == null;
        if (recienEnlazado) {
            catalogo.enlazar(producto, clave);
            if (clientePrecios.activo()) {
                reconciliarDespuesDelCommit();
            }
        } else if (clave != null && !clave.equals(producto.getCombustibleClave())) {
            throw new OperacionBloqueadaException(DATOS_DEL_CATALOGO);
        }
        String codigo = cambios.codigo() == null ? producto.getCodigo() : cambios.codigo().trim().toUpperCase();
        String unidad = cambios.unidad() == null ? producto.getUnidad() : cambios.unidad();
        // Recién enlazado, el nombre que se guarda es el oficial, sea cual sea el que llegó.
        String nombre = recienEnlazado ? producto.getNombre() : cambios.nombre().trim();
        if (producto.getCombustibleClave() != null && (!codigo.equals(producto.getCodigo())
                || !unidad.equals(producto.getUnidad()) || !nombre.equals(producto.getNombre()))) {
            throw new OperacionBloqueadaException(DATOS_DEL_CATALOGO);
        }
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
        return respuesta(producto, precioQueSeCobra(id));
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
    private static final String DATOS_DEL_CATALOGO = "Los datos de un combustible salen del catálogo";

    private static Map<String, Object> datos(Producto p) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("codigo", p.getCodigo());
        d.put("nombre", p.getNombre());
        d.put("tipo", p.getTipo());
        d.put("unidad", p.getUnidad());
        d.put("activo", p.estaActivo());
        if (p.getCombustibleClave() != null) {
            d.put("combustible", p.getCombustibleClave());
        }
        return d;
    }

    /**
     * Cambia el precio: el vigente se cierra y el nuevo empieza a regir en el mismo instante.
     * Así el historial no tiene huecos y siempre hay un solo precio vigente.
     */
    @Transactional
    public ProductoResponse cambiarPrecio(Integer id, BigDecimal nuevoPrecio, Integer usuarioId) {
        if (clientePrecios.activo()) {
            throw new OperacionBloqueadaException("Los precios los publica ms-precios");
        }
        Producto producto = obtener(id);
        // Una sede con precio propio cobra ese: cambiar el de la empresa diría «nuevo precio» sin que nada cambie.
        if (estacionDeLaCelda().flatMap(estacion -> precios
                .findByProductoIdAndEstacionIdAndVigenteHastaIsNull(id, estacion)).isPresent()) {
            throw new OperacionBloqueadaException("Esta sede cobra el precio que publica el centro: no se cambia aquí");
        }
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
        eventos.publishEvent(new HechosParaNovedad.PrecioAplicado(producto.getId(), null,
                anterior == null ? null : anterior.getPrecio(), nuevoPrecio, null, usuarioId));
        return respuesta(producto, nuevo);
    }

    /**
     * Con estación, el historial de ella. Sin estación, el de toda la empresa; en modo celda, el de la sede si tiene
     * precios propios. No se mezclan.
     */
    @Transactional(readOnly = true)
    public List<PrecioResponse> historial(Integer id, Short estacionId) {
        obtener(id);
        if (estacionId != null && !estaciones.existsById(estacionId)) {
            throw new RecursoNoEncontradoException("No existe la estación " + estacionId);
        }
        List<PrecioProducto> historial = estacionId == null
                ? historialSinEstacion(id)
                : precios.findByProductoIdAndEstacionIdOrderByVigenteDesdeDesc(id, estacionId);
        return historial.stream().map(PrecioResponse::de).toList();
    }

    /** El precio que cobra cada estación: el suyo si lo tiene (ms-precios) o, si no, el de toda la empresa. */
    @Transactional(readOnly = true)
    public List<PrecioPorEstacionResponse> preciosPorEstacion(Integer id) {
        obtener(id);
        List<PrecioProducto> vigentes = precios.findByProductoIdAndVigenteHastaIsNull(id);
        PrecioProducto empresa = vigentes.stream().filter(p -> p.getEstacionId() == null).findFirst().orElse(null);
        Map<Short, PrecioProducto> propios = vigentes.stream().filter(p -> p.getEstacionId() != null)
                .collect(Collectors.toMap(PrecioProducto::getEstacionId, Function.identity()));
        return estaciones.findAll().stream().filter(Estacion::estaActiva)
                .sorted(Comparator.comparing(Estacion::getCodigo))
                .map(e -> {
                    PrecioProducto propio = propios.get(e.getId());
                    PrecioProducto cobra = propio != null ? propio : empresa;
                    return cobra == null ? null : new PrecioPorEstacionResponse(e.getId(), e.getCodigo(), e.getNombre(),
                            cobra.getPrecio(), Fechas.enPeru(cobra.getVigenteDesde()),
                            propio != null ? "ESTACION" : "EMPRESA");
                })
                .filter(java.util.Objects::nonNull).toList();
    }

    private ProductoResponse respuesta(Producto producto, PrecioProducto vigente) {
        return ProductoResponse.de(producto, vigente, catalogo.nombreCorto(producto.getCombustibleClave()));
    }

    private Producto obtener(Integer id) {
        return productos.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el producto " + id));
    }

    /** El precio de toda la empresa: el que cambia el administrador cuando no hay ms-precios. */
    private PrecioProducto precioVigente(Integer productoId) {
        return precios.findByProductoIdAndEstacionIdIsNullAndVigenteHastaIsNull(productoId).orElse(null);
    }

    /**
     * El precio que se muestra: en modo celda, el propio de la sede (el que publica ms-precios y cobra la venta) y,
     * si no lo tiene, el de toda la empresa. Sin modo celda, el de toda la empresa, como siempre.
     */
    private PrecioProducto precioQueSeCobra(Integer productoId) {
        return estacionDeLaCelda()
                .flatMap(estacion -> precios.findByProductoIdAndEstacionIdAndVigenteHastaIsNull(productoId, estacion))
                .orElseGet(() -> precioVigente(productoId));
    }

    /**
     * Sin estación en el pedido: en modo celda, el historial de la sede si tiene precios propios. Si no los
     * tiene, el de la empresa.
     */
    private List<PrecioProducto> historialSinEstacion(Integer productoId) {
        List<PrecioProducto> propios = estacionDeLaCelda()
                .map(estacion -> precios.findByProductoIdAndEstacionIdOrderByVigenteDesdeDesc(productoId, estacion))
                .orElse(List.of());
        return propios.isEmpty() ? precios.findByProductoIdAndEstacionIdIsNullOrderByVigenteDesdeDesc(productoId) : propios;
    }

    /** La estación de esta instalación cuando corre como celda de una sede. */
    private Optional<Short> estacionDeLaCelda() {
        return celda.activo() ? estaciones.findByCodigo(celda.codigo()).map(Estacion::getId) : Optional.empty();
    }
}
