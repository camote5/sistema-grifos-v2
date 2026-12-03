package pe.edu.tecsup.grifo.novedad;

import jakarta.annotation.PreDestroy;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.tecsup.grifo.aviso.EventosDeOperacion;
import pe.edu.tecsup.grifo.caja.TurnoCaja;
import pe.edu.tecsup.grifo.caja.TurnoCajaRepository;
import pe.edu.tecsup.grifo.facturacion.Comprobante;
import pe.edu.tecsup.grifo.facturacion.ComprobanteRepository;
import pe.edu.tecsup.grifo.inventario.StockService;
import pe.edu.tecsup.grifo.inventario.dto.StockResponse;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.producto.ProductoRepository;
import pe.edu.tecsup.grifo.terminal.EventosDeActivacion;
import pe.edu.tecsup.grifo.terminal.EventosDeIngreso;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.ActivacionPendiente;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.SolicitudResponse;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Escucha los hechos de la operación después de su commit y anota la novedad (docs/v2/backend.md 4.29). Los eventos
 * solo traen identificadores: lo demás se lee aquí, en una transacción de lectura propia. Cualquier error se registra
 * y se descarta: anotar una novedad nunca hace fallar la operación que la originó.
 */
@Component
public class OyenteDeNovedades {

    /** Hasta S/ 1.00 de diferencia (falte o sobre) la caja se considera cuadrada. */
    static final BigDecimal TOLERANCIA_DE_CAJA = new BigDecimal("1.00");

    private static final Logger LOG = LoggerFactory.getLogger(OyenteDeNovedades.class);

    /** Lo que se va a anotar, ya leído. */
    private record Anotacion(String tipo, String autor, String clave, Map<String, Object> datos) {
    }

    private final Novedades novedades;
    private final TurnoCajaRepository cajas;
    private final ComprobanteRepository comprobantes;
    private final ProductoRepository productos;
    private final UsuarioRepository usuarios;
    private final StockService stock;
    private final TransactionTemplate lectura;
    private final ExecutorService revisiones = Executors.newVirtualThreadPerTaskExecutor();
    /** Siempre true salvo en las pruebas: ahí cada venta dejaría una novedad tardía (el escenario no tiene stock). */
    private final boolean revisarStockAlVender;

    public OyenteDeNovedades(Novedades novedades, TurnoCajaRepository cajas, ComprobanteRepository comprobantes,
            ProductoRepository productos, UsuarioRepository usuarios, StockService stock,
            @Value("${grifo.novedades.revisar-stock:true}") boolean revisarStockAlVender,
            PlatformTransactionManager tx) {
        this.novedades = novedades;
        this.stock = stock;
        this.revisarStockAlVender = revisarStockAlVender;
        this.cajas = cajas;
        this.comprobantes = comprobantes;
        this.productos = productos;
        this.usuarios = usuarios;
        this.lectura = new TransactionTemplate(tx);
        this.lectura.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.lectura.setReadOnly(true);
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alCambiarCaja(EventosDeOperacion.CajaCambiada evento) {
        if (!TurnoCaja.CERRADO.equals(evento.estado())) {
            return;
        }
        anotar("la caja " + evento.cajaId(), () -> {
            TurnoCaja caja = cajas.findById(evento.cajaId()).orElse(null);
            if (caja == null || caja.getDiferencia() == null
                    || caja.getDiferencia().abs().compareTo(TOLERANCIA_DE_CAJA) <= 0) {
                return null;
            }
            Map<String, Object> datos = new LinkedHashMap<>();
            datos.put("operador", caja.getOperador().nombreVisible());
            datos.put("turno", caja.getTurno() == null ? null : caja.getTurno().getNombre());
            datos.put("diferencia", monto(caja.getDiferencia()));
            return new Anotacion("caja_con_faltante", username(caja.getCerradoPor()), "caja_con_faltante:" + caja.getId(),
                    datos);
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alActualizarComprobante(EventosDeOperacion.ComprobanteActualizado evento) {
        if (!Comprobante.RECHAZADO.equals(evento.estado())) {
            return;
        }
        anotar("el comprobante " + evento.comprobanteId(), () -> {
            Comprobante comprobante = comprobantes.findById(evento.comprobanteId()).orElse(null);
            if (comprobante == null) {
                return null;
            }
            Map<String, Object> datos = new LinkedHashMap<>();
            datos.put("comprobante", comprobante.numeroCompleto());
            datos.put("motivo", comprobante.getMensajeRespuesta());
            return new Anotacion("comprobante_rechazado", null, "comprobante_rechazado:" + comprobante.getId(), datos);
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alSolicitarIngreso(EventosDeIngreso.Solicitado evento) {
        SolicitudResponse solicitud = evento.solicitud();
        anotar("el ingreso " + solicitud.sesionId(), () -> {
            Map<String, Object> datos = new LinkedHashMap<>();
            datos.put("operador", solicitud.nombre());
            datos.put("terminal", solicitud.terminalCodigo());
            datos.put("isla", solicitud.islaCodigo());
            return new Anotacion("ingreso_pendiente", null, "ingreso_pendiente:" + solicitud.sesionId(), datos);
        });
    }

    /** Un equipo pide activarse como terminal: el administrador debe asignarle su terminal y aprobarlo (4.1). */
    @TransactionalEventListener(fallbackExecution = true)
    public void alSolicitarActivacion(EventosDeActivacion.Solicitada evento) {
        ActivacionPendiente solicitud = evento.solicitud();
        anotar("la activación " + solicitud.id(), () -> {
            Map<String, Object> datos = new LinkedHashMap<>();
            datos.put("equipo", solicitud.referencia());
            datos.put("solicitud", solicitud.id());
            return new Anotacion("activacion_pendiente", null, "activacion_pendiente:" + solicitud.id(), datos);
        });
    }

    /** Solo el precio de un combustible: el de un producto de tienda no es novedad. */
    @TransactionalEventListener(fallbackExecution = true)
    public void alAplicarPrecio(HechosParaNovedad.PrecioAplicado evento) {
        anotar("el precio del producto " + evento.productoId(), () -> {
            Producto producto = productos.findById(evento.productoId()).orElse(null);
            if (producto == null || !"COMBUSTIBLE".equals(producto.getTipo())) {
                return null;
            }
            Map<String, Object> datos = new LinkedHashMap<>();
            datos.put("combustible", producto.getNombre());
            datos.put("anterior", evento.anterior() == null ? null : monto(evento.anterior()));
            datos.put("nuevo", monto(evento.nuevo()));
            datos.put("origen", evento.origen());
            return new Anotacion("precio_cambiado", username(evento.usuarioId()), null, datos);
        });
    }

    @TransactionalEventListener(fallbackExecution = true)
    public void alCambiarBloqueo(HechosParaNovedad.BloqueoCambiado evento) {
        anotar("el bloqueo de la estación " + evento.estacionId(), () -> {
            Map<String, Object> datos = new LinkedHashMap<>();
            if (evento.bloqueada()) {
                datos.put("motivo", evento.motivo());
            }
            return new Anotacion(evento.bloqueada() ? "estacion_bloqueada" : "estacion_desbloqueada",
                    username(evento.usuarioId()), null, datos);
        });
    }

    /** El stock se calcula en un hilo virtual propio: la venta responde sin esperarlo (nunca falla por él). */
    @TransactionalEventListener(fallbackExecution = true)
    public void alRegistrarVenta(EventosDeOperacion.VentaRegistrada evento) {
        if (!revisarStockAlVender) {
            return;
        }
        try {
            revisiones.execute(() -> revisarStock(evento.ventaId()));
        } catch (RuntimeException e) {
            LOG.warn("No se pudo revisar el stock de la venta {}: {}", evento.ventaId(), e.toString());
        }
    }

    /**
     * Cada tanque de los despachos de la venta que quedó en 0 o menos deja una novedad por vaciada: la clave lleva la
     * última recepción, así que solo una nueva recepción la vuelve a armar. La recepción se lee antes que el stock: si
     * llega una en medio, el stock ya sale positivo y no se gasta la clave nueva.
     */
    public void revisarStock(Long ventaId) {
        try {
            for (Integer tanqueId : novedades.tanquesDeLaVenta(ventaId)) {
                anotar("el stock del tanque " + tanqueId, () -> {
                    int recepcion = novedades.ultimaRecepcion(tanqueId);
                    StockResponse tanque = stock.calcularStock(tanqueId);
                    if (tanque.stockGal().signum() > 0) {
                        return null;
                    }
                    Map<String, Object> datos = new LinkedHashMap<>();
                    datos.put("tanque", tanque.tanque());
                    datos.put("combustible", tanque.producto());
                    return new Anotacion("tanque_sin_stock", null,
                            "tanque_sin_stock:" + tanqueId + ":" + recepcion, datos);
                });
            }
        } catch (RuntimeException e) {
            LOG.warn("No se pudo revisar el stock de la venta {}: {}", ventaId, e.toString());
        }
    }

    @PreDestroy
    void cerrar() {
        revisiones.shutdown();
    }

    private void anotar(String hecho, Supplier<Anotacion> leer) {
        try {
            Anotacion anotacion = lectura.execute(estado -> leer.get());
            if (anotacion != null) {
                novedades.anotar(anotacion.tipo(), anotacion.autor(), anotacion.clave(), anotacion.datos());
            }
        } catch (RuntimeException e) {
            LOG.warn("No se pudo anotar la novedad de {}: {}", hecho, e.toString());
        }
    }

    private String username(Integer usuarioId) {
        return usuarioId == null ? null : usuarios.findById(usuarioId).map(this::username).orElse(null);
    }

    private String username(Usuario usuario) {
        return usuario == null ? null : usuario.getUsername();
    }

    /** Los montos van como texto con dos decimales: "-20.00". */
    private static String monto(BigDecimal valor) {
        return valor.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
