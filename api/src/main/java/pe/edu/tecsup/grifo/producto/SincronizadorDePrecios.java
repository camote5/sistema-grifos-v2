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

    /** Al recibir el aviso: responde de inmediato y sincroniza aparte. */
    public void sincronizarEnSegundoPlano() {
        CompletableFuture.runAsync(this::sincronizar, SEGUNDO_PLANO);
    }

    /** Devuelve cuántos precios aplicó. Una sola sincronización a la vez; no lanza nunca. */
    public synchronized int sincronizar() {
        if (!cliente.activo()) {
            return 0;
        }
        try {
            long desde = jdbc.queryForObject("SELECT version FROM sincronizacion_precios WHERE id = 1", Long.class);
            ClientePrecios.RespuestaPrecios respuesta = cliente.vigentes(desde);
            if (respuesta == null) {
                return 0;
            }
            Integer aplicados = transaccion.execute(s -> aplicar(respuesta, desde));
            return aplicados == null ? 0 : aplicados;
        } catch (RuntimeException e) {
            log.warn("No se pudieron sincronizar los precios con ms-precios (la API sigue con los que tiene): {}",
                    e.getMessage());
            return 0;
        }
    }

    private int aplicar(ClientePrecios.RespuestaPrecios respuesta, long desde) {
        List<Integer> registrador = jdbc.queryForList("SELECT id FROM usuario WHERE username = ?", Integer.class,
                AdministradorInicial.CUENTA_DE_PRECIOS);
        if (registrador.isEmpty()) {
            throw new IllegalStateException("Falta la cuenta técnica " + AdministradorInicial.CUENTA_DE_PRECIOS
                    + " (migración V29)");
        }
        long mayor = Math.max(desde, respuesta.version());
        int aplicados = 0;
        List<ClientePrecios.PrecioRemoto> lista = respuesta.precios() == null ? List.<ClientePrecios.PrecioRemoto>of()
                : respuesta.precios().stream().sorted(java.util.Comparator.comparingLong(
                        ClientePrecios.PrecioRemoto::version)).toList();
        for (ClientePrecios.PrecioRemoto p : lista) {
            mayor = Math.max(mayor, p.version());
            if (p.version() <= desde || p.precio() == null || p.precio().signum() <= 0) {
                continue;
            }
            var estacion = estaciones.findByCodigo(p.sede());
            var producto = productos.findByCodigo(p.producto());
            if (estacion.isEmpty() || producto.isEmpty()) {
                log.warn("Precio de ms-precios para la sede {} y el producto {}: alguno no existe en la API, se omite",
                        p.sede(), p.producto());
                continue;
            }
            if (aplicarUno(p, estacion.get().getId(), producto.get(), registrador.get(0))) {
                aplicados++;
            }
        }
        jdbc.update("UPDATE sincronizacion_precios SET version = ?, actualizado_en = ? WHERE id = 1 AND version < ?",
                mayor, Fechas.ahora(), mayor);
        return aplicados;
    }

    private boolean aplicarUno(ClientePrecios.PrecioRemoto p, Short estacionId, Producto producto, Integer usuarioId) {
        OffsetDateTime momento = Fechas.ahora();
        BigDecimal precio = p.precio().setScale(2, java.math.RoundingMode.HALF_UP);
        var anterior = precios.findByProductoIdAndEstacionIdAndVigenteHastaIsNull(producto.getId(), estacionId);
        if (anterior.isPresent()) {
            PrecioProducto vigente = anterior.get();
            if (vigente.getPrecio().compareTo(precio) == 0) {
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
        return true;
    }
}
