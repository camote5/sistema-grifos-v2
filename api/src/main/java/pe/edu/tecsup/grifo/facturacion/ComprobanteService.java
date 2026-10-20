package pe.edu.tecsup.grifo.facturacion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.cliente.ClienteRepository;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.facturacion.dto.ComprobanteDtos.ComprobanteResponse;
import pe.edu.tecsup.grifo.venta.Venta;
import pe.edu.tecsup.grifo.venta.VentaRepository;

/**
 * Comprobantes electrónicos (docs/v2/backend.md 4.3 a 4.5): se crean dentro de la transacción de
 * la venta o de la anulación, con su número ya tomado, y quedan en cola para el emisor.
 */
@Service
public class ComprobanteService {

    private final ComprobanteRepository comprobantes;
    private final SerieComprobanteRepository series;
    private final Correlativos correlativos;
    private final VentaRepository ventas;
    private final ClienteRepository clientes;

    public ComprobanteService(ComprobanteRepository comprobantes, SerieComprobanteRepository series,
            Correlativos correlativos, VentaRepository ventas, ClienteRepository clientes) {
        this.comprobantes = comprobantes;
        this.series = series;
        this.correlativos = correlativos;
        this.ventas = ventas;
        this.clientes = clientes;
    }

    /** Crea la factura o boleta de la venta, en su misma transacción (la llama VentaService). */
    @Transactional
    public Comprobante emitir(Venta venta, TipoComprobante tipo, DatosCliente cliente, Short estacionId,
            Integer usuarioId, OffsetDateTime ahora) {
        SerieComprobante serie = serieActiva(estacionId, tipo.codigo(), tipo.letraSerie(),
                tipo == TipoComprobante.FACTURA ? "facturas" : "boletas");
        int numero = correlativos.siguiente(serie.getId());
        return comprobantes.save(new Comprobante(venta, serie, numero, ahora, cliente, venta.getSubtotal(),
                venta.getIgv(), venta.getTotal(), null, null, null, usuarioId));
    }

    /**
     * Anula un comprobante aceptado con una nota de crédito por el total. En la misma transacción
     * la venta queda anulada y, si fue a crédito, el monto vuelve a la línea del cliente. El
     * comprobante original pasa a ANULADO cuando SUNAT acepta la nota.
     */
    @Transactional
    public Long anularConNotaDeCredito(Long id, String motivo, String descripcion, Sesion sesion) {
        Comprobante original = comprobantes.paraActualizar(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el comprobante " + id));
        if (TipoComprobante.NOTA_CREDITO.codigo().equals(original.getTipo())) {
            throw new ReglaDeNegocioException("Una nota de crédito no se anula con otra nota de crédito");
        }
        if (!original.esValidoAnteSunat()) {
            throw new ReglaDeNegocioException("Solo se anula un comprobante aceptado por SUNAT; "
                    + original.numeroCompleto() + " está " + original.getEstado());
        }
        if ("02".equals(motivo) && !TipoComprobante.FACTURA.codigo().equals(original.getTipo())) {
            throw new ReglaDeNegocioException("El motivo 02 (error en el RUC) solo aplica a facturas");
        }
        if (comprobantes.notaDeCreditoDe(id).isPresent()) {
            throw new DatoDuplicadoException("El comprobante " + original.numeroCompleto()
                    + " ya tiene una nota de crédito");
        }
        Venta venta = ventas.paraActualizar(original.getVenta().getId()).orElseThrow();
        OffsetDateTime ahora = Fechas.ahora();
        SerieComprobante serie = serieActiva(original.getSerieComprobante().getEstacion().getId(),
                TipoComprobante.NOTA_CREDITO.codigo(), original.getSerie().charAt(0), "notas de crédito");
        int numero = correlativos.siguiente(serie.getId());
        Comprobante nota = comprobantes.save(new Comprobante(venta, serie, numero, ahora, original.cliente(),
                original.getGravada(), original.getIgv(), original.getTotal(), original, motivo, descripcion.trim(),
                sesion.usuarioId()));
        venta.anular(sesion.usuarioId(), descripcion.trim(), ahora);
        BigDecimal credito = venta.montoACredito();
        if (credito.signum() > 0 && venta.getCliente() != null) {
            clientes.paraActualizar(venta.getCliente().getId()).orElseThrow().abonar(credito);
        }
        return nota.getId();
    }

    /** Pone el comprobante primero en la cola; el controlador lo intenta enviar enseguida. */
    @Transactional
    public void reintentar(Long id) {
        Comprobante comprobante = comprobantes.paraActualizar(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el comprobante " + id));
        if (!comprobante.enCola()) {
            throw new ReglaDeNegocioException("El comprobante " + comprobante.numeroCompleto()
                    + " no está en cola; su estado es " + comprobante.getEstado());
        }
        comprobante.reintentarDesde(Fechas.ahora());
    }

    /** Comprobantes de un día (hoy si no se indica). Un operador solo ve los de sus ventas. */
    @Transactional(readOnly = true)
    public List<ComprobanteResponse> listar(LocalDate fecha, String estado, String tipo, Short estacionId,
            Sesion sesion) {
        LocalDate dia = fecha != null ? fecha : LocalDate.now(Fechas.ZONA);
        OffsetDateTime desde = dia.atStartOfDay(Fechas.ZONA).toOffsetDateTime();
        return comprobantes.buscar(desde, desde.plusDays(1), estado, tipo, estacionId).stream()
                .filter(c -> puedeVer(c, sesion))
                .map(ComprobanteResponse::de)
                .toList();
    }

    @Transactional(readOnly = true)
    public ComprobanteResponse buscar(Long id, Sesion sesion) {
        Comprobante comprobante = comprobantes.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el comprobante " + id));
        if (!puedeVer(comprobante, sesion)) {
            throw new AccesoDenegadoException("Solo puedes ver los comprobantes de tus ventas");
        }
        return ComprobanteResponse.de(comprobante);
    }

    private static boolean puedeVer(Comprobante c, Sesion sesion) {
        return !"OPERADOR".equals(sesion.rol())
                || c.getVenta().getCaja().getOperador().getId().equals(sesion.usuarioId());
    }

    private SerieComprobante serieActiva(Short estacionId, String tipo, char letra, String descripcion) {
        return series.activa(estacionId, tipo, String.valueOf(letra))
                .orElseThrow(() -> new ReglaDeNegocioException(
                        "La estación no tiene una serie activa para " + descripcion));
    }
}
