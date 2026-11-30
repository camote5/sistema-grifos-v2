package pe.edu.tecsup.grifo.producto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import pe.edu.tecsup.grifo.aviso.EventosDeOperacion;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.estacion.EstacionRepository;
import pe.edu.tecsup.grifo.novedad.HechosParaNovedad;
import pe.edu.tecsup.grifo.usuario.AdministradorInicial;

/**
 * Copia a la API los precios por estación que publica ms-precios. Activo solo con GRIFO_PRECIOS_URL. Cada 30 s y
 * al recibir el aviso pide lo posterior a la última versión aplicada. Nunca lanza ni frena una venta: si ms-precios
 * no responde, registra un aviso y la API sigue vendiendo con el último precio que copió.
 */
@Component
@EnableScheduling
public class SincronizadorDePrecios {

    private static final Logger log = LoggerFactory.getLogger(SincronizadorDePrecios.class);
    private static final ExecutorService SEGUNDO_PLANO = Executors.newVirtualThreadPerTaskExecutor();

    private final ClientePrecios cliente;
    private final PrecioProductoRepository precios;
    private final ProductoRepository productos;
    private final EstacionRepository estaciones;
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher eventos;
    private final TransactionTemplate transaccion;
    /** Pares «sede|producto» que ms-precios publicó y la API aún no conoce (en memoria; al arrancar se reconcilia). */
    private final java.util.Set<String> desconocidos = java.util.concurrent.ConcurrentHashMap.newKeySet();

    public SincronizadorDePrecios(ClientePrecios cliente, PrecioProductoRepository precios,
            ProductoRepository productos, EstacionRepository estaciones, JdbcTemplate jdbc,
            ApplicationEventPublisher eventos, PlatformTransactionManager tx) {
        this.cliente = cliente;
        this.precios = precios;
        this.productos = productos;
        this.estaciones = estaciones;
        this.jdbc = jdbc;
        this.eventos = eventos;
        this.transaccion = new TransactionTemplate(tx);
    }

    public boolean estaActivo() {
        return cliente.activo();
    }

    /** Cada 30 s: si el aviso se perdió o ms-precios estuvo caído, la API se pone al día sola. */
    @Scheduled(initialDelayString = "PT20S", fixedDelayString = "PT30S")
    void sincronizarPeriodicamente() {
        sincronizar();
    }

    /**
     * Al arrancar y cada 10 min: compara TODOS los precios actuales de ms-precios con los de la API, sin depender de
     * {@code desdeVersion}. Recupera lo que la API no conocía cuando llegó (una sede o un combustible nuevo), lo perdido
     * por un aviso fallido y el caso de un ms-precios restaurado a una base anterior.
     */
    @Scheduled(initialDelayString = "PT15S", fixedDelayString = "PT10M")
    void reconciliarPeriodicamente() {
        reconciliar();
    }

    /** Al recibir el aviso: responde de inmediato y sincroniza aparte. */
    public void sincronizarEnSegundoPlano() {
        CompletableFuture.runAsync(this::sincronizar, SEGUNDO_PLANO);
    }

    /**
     * Pide la reconciliación completa sin que quien llama espere a ms-precios. En otro hilo no hay transacción ni
     * conexión enlazada: la llamada HTTP no retiene ninguna conexión de la base.
     */
    public void reconciliarEnSegundoPlano() {
        CompletableFuture.runAsync(() -> reconciliar(false), SEGUNDO_PLANO);
    }

    /** Devuelve cuántos precios aplicó. Una sola sincronización a la vez; no lanza nunca. */
    public synchronized int sincronizar() {
        if (!cliente.activo()) {
            return 0;
        }
        int aplicados = 0;
        try {
            if (hayDesconocidosQueYaExisten()) {
                aplicados += reconciliar();
            }
            long desde = versionGuardada();
            ClientePrecios.RespuestaPrecios respuesta = cliente.vigentes(desde);
            if (respuesta == null) {
                return aplicados;
            }
            if (respuesta.version() < desde) {
                // ms-precios volvió a una versión anterior (base restaurada): la API ya no puede fiarse de su cursor
                log.error("ms-precios informa la versión {} y la API ya había aplicado la {}: se reconcilian todos los "
                        + "precios y se reajusta el cursor", respuesta.version(), desde);
                // si la reconciliación falla, la excepción sale: el cursor NO se reajusta y se reintenta en el próximo ciclo
                aplicados += reconciliarConAutoridad(respuesta.version());
                jdbc.update("UPDATE sincronizacion_precios SET version = ?, actualizado_en = ? WHERE id = 1",
                        respuesta.version(), Fechas.ahora());
                return aplicados;
            }
            Integer nuevos = transaccion.execute(s -> aplicar(respuesta, desde));
            return aplicados + (nuevos == null ? 0 : nuevos);
        } catch (RuntimeException e) {
            log.warn("No se pudieron sincronizar los precios con ms-precios (la API sigue con los que tiene): {}",
                    e.getMessage());
            return aplicados;
        }
    }

    public int reconciliar() {
        return reconciliar(false);
    }

    /**
     * Aplica el precio actual de cada sede y combustible de ms-precios. Sin {@code autoridad} solo cuenta si su versión
     * es mayor que la ya aplicada (idempotente, ignora lo viejo); con ella (ms-precios retrocedió) manda ms-precios.
     */
    public synchronized int reconciliar(boolean autoridad) {
        if (!cliente.activo()) {
            return 0;
        }
        try {
            ClientePrecios.RespuestaPrecios respuesta = cliente.vigentes(0);
            if (respuesta == null) {
                return 0;
            }
            Integer aplicados = transaccion.execute(s -> aplicarLista(respuesta, 0, autoridad));
            return aplicados == null ? 0 : aplicados;
        } catch (RuntimeException e) {
            log.warn("No se pudo reconciliar los precios con ms-precios: {}", e.getMessage());
            return 0;
        }
    }

    /**
     * Reconcilia sin atrapar errores y en una sola transacción: baja a {@code versionMs} toda {@code version_precios}
     * mayor (también la de pares con precio igual o que ms-precios ya no trae) y aplica lo que informa ms-precios.
     */
    private int reconciliarConAutoridad(long versionMs) {
        ClientePrecios.RespuestaPrecios respuesta = cliente.vigentes(0);
        if (respuesta == null) {
            throw new IllegalStateException("ms-precios no respondió a la reconciliación");
        }
        Integer aplicados = transaccion.execute(s -> {
            precios.bajarVersionesPor(versionMs);
            return aplicarLista(respuesta, 0, true);
        });
        return aplicados == null ? 0 : aplicados;
    }

    private long versionGuardada() {
        return jdbc.queryForObject("SELECT version FROM sincronizacion_precios WHERE id = 1", Long.class);
    }

    private boolean hayDesconocidosQueYaExisten() {
        return desconocidos.stream().anyMatch(clave -> {
            String[] partes = clave.split("\\|", 2);
            return estaciones.findByCodigo(partes[0]).isPresent() && buscarProducto(partes[1]).isPresent();
        });
    }

    /**
     * Una clave del catálogo se busca SOLO por clave: {@code GLP} y {@code GNV} también son códigos válidos de producto
     * y un precio nunca debe caer en un producto de tienda ni en un combustible sin clave que se llame igual. Cualquier
     * otra referencia (un ms-precios anterior mandaba el código, p. ej. {@code 002}) se busca por código y solo vale un
     * combustible. Nunca se empareja por parecerse en el nombre.
     */
    private java.util.Optional<Producto> buscarProducto(String referencia) {
        if (esClaveDelCatalogo(referencia)) {
            return productos.findByCombustibleClave(referencia);
        }
        return productos.findByCodigo(referencia).filter(p -> "COMBUSTIBLE".equals(p.getTipo()));
    }

    private boolean esClaveDelCatalogo(String referencia) {
        Integer cuantos = jdbc.queryForObject("SELECT count(*) FROM combustible WHERE clave = ?", Integer.class,
                referencia);
        return cuantos != null && cuantos > 0;
    }

    private int aplicar(ClientePrecios.RespuestaPrecios respuesta, long desde) {
        int aplicados = aplicarLista(respuesta, desde, false);
        // solo hasta la mayor versión que de verdad recibió: nunca una que no vio (I1)
        long mayor = respuesta.precios() == null ? desde : respuesta.precios().stream()
                .mapToLong(ClientePrecios.PrecioRemoto::version).max().orElse(desde);
        if (mayor > desde) {
            jdbc.update("UPDATE sincronizacion_precios SET version = ?, actualizado_en = ? WHERE id = 1 AND version < ?",
                    mayor, Fechas.ahora(), mayor);
        }
        return aplicados;
    }

    private int aplicarLista(ClientePrecios.RespuestaPrecios respuesta, long desde, boolean autoridad) {
        Integer registrador = cuentaTecnica();
        int aplicados = 0;
        List<ClientePrecios.PrecioRemoto> lista = respuesta.precios() == null ? List.<ClientePrecios.PrecioRemoto>of()
                : respuesta.precios().stream().sorted(java.util.Comparator.comparingLong(
                        ClientePrecios.PrecioRemoto::version)).toList();
        for (ClientePrecios.PrecioRemoto p : lista) {
            if (p.version() <= desde || p.precio() == null || p.precio().signum() <= 0) {
                continue;
            }
            var estacion = estaciones.findByCodigo(p.sede());
            var producto = buscarProducto(p.producto());
            String clave = p.sede() + "|" + p.producto();
            if (estacion.isPresent() && producto.isEmpty() && esClaveDelCatalogo(p.producto())) {
                // un combustible del catálogo que esta API no habilitó: no es un error y no queda pendiente; al
                // habilitarlo se pide la reconciliación y el precio llega entonces
                log.debug("Precio de ms-precios para {} en la sede {}: ese combustible no está habilitado en la API",
                        p.producto(), p.sede());
                continue;
            }
            if (estacion.isEmpty() || producto.isEmpty()) {
                // no se pierde: queda anotado y se reconcilia cuando aparezca (y cada 10 min, y al arrancar)
                // se avisa una sola vez por par: la reconciliación (cada 10 min) no llena el registro de lo mismo
                if (desconocidos.add(clave)) {
                    log.warn("Precio de ms-precios para la sede {} y el producto {}: alguno no existe en la API todavía; "
                            + "se aplicará cuando aparezca", p.sede(), p.producto());
                } else {
                    log.debug("Sigue sin existir la sede {} o el producto {} (precio de ms-precios pendiente)", p.sede(),
                            p.producto());
                }
                continue;
            }
            desconocidos.remove(clave);
            if (aplicarUno(p, estacion.get().getId(), producto.get(), registrador, autoridad)) {
                aplicados++;
            }
        }
        return aplicados;
    }

    /** El id de la cuenta técnica; si alguien la renombró o la borró, se recrea (inactiva, sin clave usable). */
    private Integer cuentaTecnica() {
        List<Integer> ids = jdbc.queryForList("SELECT id FROM usuario WHERE username = ?", Integer.class,
                AdministradorInicial.CUENTA_DE_PRECIOS);
        if (!ids.isEmpty()) {
            return ids.get(0);
        }
        log.error("Falta la cuenta técnica {}: se vuelve a crear", AdministradorInicial.CUENTA_DE_PRECIOS);
        return jdbc.queryForObject("INSERT INTO usuario (username, password_hash, rol_id, activo)"
                + " SELECT ?, '!', r.id, false FROM rol r WHERE r.codigo = 'REPORTES' RETURNING id", Integer.class,
                AdministradorInicial.CUENTA_DE_PRECIOS);
    }

    private boolean aplicarUno(ClientePrecios.PrecioRemoto p, Short estacionId, Producto producto, Integer usuarioId,
            boolean autoridad) {
        OffsetDateTime momento = Fechas.ahora();
        BigDecimal precio = p.precio().setScale(2, java.math.RoundingMode.HALF_UP);
        var anterior = precios.findByProductoIdAndEstacionIdAndVigenteHastaIsNull(producto.getId(), estacionId);
        if (anterior.isPresent()) {
            PrecioProducto vigente = anterior.get();
            // idempotente: lo que ya se aplicó, o una versión más vieja que la que la API tiene, no se vuelve a aplicar
            if (!autoridad && vigente.getVersionPrecios() != null && vigente.getVersionPrecios() >= p.version()) {
                return false;
            }
            if (vigente.getPrecio().compareTo(precio) == 0) {
                if (autoridad && vigente.getVersionPrecios() != null && vigente.getVersionPrecios() != p.version()) {
                    // el precio es el mismo pero la numeración es la de ms-precios: si no, ignoraría sus versiones siguientes
                    vigente.renumerar(p.version());
                    precios.save(vigente);
                }
                return false;   // el mismo precio: no hay nada que cambiar ni avisar
            }
            if (!momento.isAfter(vigente.getVigenteDesde())) {
                momento = vigente.getVigenteDesde().plus(1, ChronoUnit.MICROS);   // dos versiones en la misma tanda
            }
            vigente.cerrar(momento);
            // sin este flush, el nuevo se insertaría con el anterior aún vigente y violaría ux_precio_vigente
            precios.saveAndFlush(vigente);
        }
        precios.save(new PrecioProducto(producto, precio, momento, usuarioId, estacionId, p.version()));
        eventos.publishEvent(new EventosDeOperacion.PrecioCambiado(producto.getId(), precio, estacionId));
        // lo publicó ms-precios: la novedad no tiene autor en la sede (usuarioId es la cuenta técnica)
        eventos.publishEvent(new HechosParaNovedad.PrecioAplicado(producto.getId(), estacionId,
                anterior.map(PrecioProducto::getPrecio).orElse(null), precio, p.origen(), null));
        return true;
    }
}
