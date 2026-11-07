package pe.edu.tecsup.grifo.credito;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.cliente.ClienteRepository;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.AdjuntoResponse;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.Aplicacion;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.CargoCredito;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.DevolucionResponse;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.EstadoDeCuenta;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.PagoCreditoResponse;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.PagoRequest;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.PeriodoCredito;
import pe.edu.tecsup.grifo.facturacion.ArchivoComprobanteRepository;
import pe.edu.tecsup.grifo.facturacion.Comprobante;
import pe.edu.tecsup.grifo.facturacion.ComprobanteRepository;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.venta.Venta;
import pe.edu.tecsup.grifo.venta.VentaDetalle;

/**
 * Estado de cuenta por mes, cobranzas y sus documentos (docs/v2/backend.md 4.15). No hay saldo a favor:
 * un pago no supera la deuda. Los pagos se aplican a los meses más antiguos primero.
 */
@Service
public class CuentaCreditoService {

    private final ClienteRepository clientes;
    private final LibroCredito libro;
    private final MovimientoCreditoRepository movimientos;
    private final PagoClienteRepository pagos;
    private final DocumentoAdjuntoRepository adjuntos;
    private final DevolucionCreditoRepository devoluciones;
    private final ComprobanteRepository comprobantes;
    private final EstadosDeLinea estados;
    private final ArchivoComprobanteRepository archivos;

    public CuentaCreditoService(ClienteRepository clientes, LibroCredito libro, MovimientoCreditoRepository movimientos,
            PagoClienteRepository pagos, DocumentoAdjuntoRepository adjuntos, DevolucionCreditoRepository devoluciones,
            ComprobanteRepository comprobantes, EstadosDeLinea estados,
            ArchivoComprobanteRepository archivos) {
        this.archivos = archivos;
        this.clientes = clientes;
        this.libro = libro;
        this.movimientos = movimientos;
        this.pagos = pagos;
        this.adjuntos = adjuntos;
        this.devoluciones = devoluciones;
        this.comprobantes = comprobantes;
        this.estados = estados;
    }

    @Transactional(readOnly = true)
    public List<PeriodoCredito> periodos(Integer clienteId) {
        return libro.periodos(cliente(clienteId).getId());
    }

    /** El mes pedido (AAAA-MM) o el actual, con sus ventas a crédito, pagos aplicados y devoluciones. */
    @Transactional(readOnly = true)
    public EstadoDeCuenta cuenta(Integer clienteId, LocalDate mes) {
        Cliente cliente = cliente(clienteId);
        LocalDate periodo = (mes != null ? mes : Fechas.ahora().atZoneSameInstant(Fechas.ZONA).toLocalDate())
                .withDayOfMonth(1);
        PeriodoCredito resumen = libro.periodos(clienteId).stream().filter(p -> p.mes().equals(periodo)).findFirst()
                .orElse(new PeriodoCredito(periodo, cero(), cero(), cero(), "PENDIENTE"));
        List<CargoCredito> cargos = new ArrayList<>();
        List<Integer> pagosDelMes = new ArrayList<>();
        for (MovimientoCredito m : movimientos.porCliente(clienteId)) {
            if (!m.getPeriodo().equals(periodo)) {
                continue;
            }
            if (MovimientoCredito.CONSUMO.equals(m.getTipo())) {
                cargos.add(cargo(m.getVenta(), m.getMonto()));
            } else if (MovimientoCredito.PAGO.equals(m.getTipo()) && !pagosDelMes.contains(m.getPago().getId())) {
                pagosDelMes.add(m.getPago().getId());
            }
        }
        // Un pago repartido entre meses aparece en cada uno con lo que se aplicó a ese mes.
        List<PagoCreditoResponse> pagosRespuesta = pagos.deCliente(clienteId).stream()
                .filter(p -> pagosDelMes.contains(p.getId()))
                .map(p -> respuesta(p).conAplicadoAlMes(movimientos.aplicacionesDe(p.getId()).stream()
                        .filter(m -> m.getPeriodo().equals(periodo)).map(MovimientoCredito::getMonto)
                        .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(2)))
                .toList();
        List<DevolucionResponse> devolucionesDelMes = devoluciones.deCliente(clienteId).stream()
                .filter(d -> LibroCredito.periodoDe(d.getVenta().getFechaHora()).equals(periodo))
                .map(this::respuesta).toList();
        return new EstadoDeCuenta(periodo, resumen.estado(), resumen.cargado(), resumen.pagado(), resumen.pendiente(),
                cliente.getSaldoPendiente(), disponible(cliente), cargos, pagosRespuesta, devolucionesDelMes);
    }

    /** Un pago registrado: {@code nuevo} es false si el mismo uuid ya estaba (doble envío del formulario). */
    public record RegistroDePago(PagoCreditoResponse pago, boolean nuevo) {
    }

    @Transactional
    public RegistroDePago registrarPago(Integer clienteId, PagoRequest datos, Sesion sesion) {
        Cliente cliente = clientes.paraActualizar(clienteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el cliente " + clienteId));
        // Después del bloqueo del cliente: dos envíos a la vez se ordenan y el segundo encuentra el primero.
        if (datos.uuid() != null) {
            Optional<PagoCliente> previo = pagos.findByUuid(datos.uuid())
                    .filter(p -> p.getCliente().getId().equals(clienteId));
            if (previo.isPresent()) {
                return new RegistroDePago(respuesta(previo.get()), false);
            }
        }
        BigDecimal monto = datos.monto().setScale(2);
        if (monto.compareTo(cliente.getSaldoPendiente()) > 0) {
            throw new ReglaDeNegocioException("El pago supera la deuda (S/ "
                    + cliente.getSaldoPendiente().setScale(2).toPlainString() + ")");
        }
        OffsetDateTime ahora = Fechas.ahora();
        PagoCliente pago = pagos.save(new PagoCliente(cliente, ahora, monto, datos.medio(), vacioANulo(datos.referencia()),
                vacioANulo(datos.observacion()), sesion.usuarioId(), datos.uuid()));
        BigDecimal restante = monto;
        for (PeriodoCredito periodo : libro.periodos(clienteId)) {
            if (restante.signum() == 0) {
                break;
            }
            if (periodo.pendiente().signum() <= 0) {
                continue;
            }
            BigDecimal aplicado = restante.min(periodo.pendiente());
            libro.registrar(new MovimientoCredito(cliente, periodo.mes(), MovimientoCredito.PAGO, aplicado, null, pago,
                    ahora, sesion.usuarioId()));
            restante = restante.subtract(aplicado);
        }
        cliente.ajustarSaldo(monto.negate());
        estados.revisarTrasPago(cliente, hoy(), ahora);
        return new RegistroDePago(respuesta(pago), true);
    }

    @Transactional
    public PagoCreditoResponse anularPago(Integer clienteId, Integer pagoId, String motivo, Sesion sesion) {
        Cliente cliente = clientes.paraActualizar(clienteId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el cliente " + clienteId));
        PagoCliente pago = pagoDe(clienteId, pagoId);
        OffsetDateTime ahora = Fechas.ahora();
        pago.anular(motivo.trim(), sesion.usuarioId(), ahora);
        Map<LocalDate, BigDecimal> anuladoPorMes = new TreeMap<>();
        for (MovimientoCredito aplicado : movimientos.aplicacionesDe(pagoId)) {
            libro.registrar(new MovimientoCredito(cliente, aplicado.getPeriodo(), MovimientoCredito.ANULACION_PAGO,
                    aplicado.getMonto(), null, pago, ahora, sesion.usuarioId()));
            anuladoPorMes.merge(aplicado.getPeriodo(), aplicado.getMonto(), BigDecimal::add);
        }
        cliente.ajustarSaldo(pago.getMonto());
        cancelarDevolucionesSinPago(cliente, pago, anuladoPorMes, ahora, sesion.usuarioId());
        estados.revisarTrasAnularPago(cliente, hoy(), ahora);
        return respuesta(pago);
    }

    /**
     * Una devolución pendiente existe porque un pago cubría la venta anulada. Si ese pago se anula, lo que deja
     * de estar pagado en el mes ya no se devuelve: pasa a bajar la deuda como anulación. Lo que sigue cubierto
     * por otros pagos queda como una devolución pendiente nueva.
     */
    private void cancelarDevolucionesSinPago(Cliente cliente, PagoCliente pago, Map<LocalDate, BigDecimal> anuladoPorMes,
            OffsetDateTime ahora, Integer por) {
        for (DevolucionCredito devolucion : devoluciones.pendientesDe(cliente.getId())) {
            LocalDate mes = LibroCredito.periodoDe(devolucion.getVenta().getFechaHora());
            BigDecimal sinPago = anuladoPorMes.getOrDefault(mes, BigDecimal.ZERO);
            if (sinPago.signum() == 0) {
                continue;
            }
            BigDecimal cancelado = sinPago.min(devolucion.getMonto());
            devolucion.cancelar();
            libro.registrar(new MovimientoCredito(cliente, mes, MovimientoCredito.ANULACION, cancelado,
                    devolucion.getVenta(), pago, ahora, por));
            cliente.ajustarSaldo(cancelado.negate());
            BigDecimal sigue = devolucion.getMonto().subtract(cancelado);
            if (sigue.signum() > 0) {
                devoluciones.save(new DevolucionCredito(cliente, devolucion.getVenta(), sigue, ahora));
            }
            anuladoPorMes.put(mes, sinPago.subtract(cancelado));
        }
    }

    @Transactional
    public AdjuntoResponse adjuntarAPago(Integer clienteId, Integer pagoId, MultipartFile archivo, Sesion sesion) {
        PagoCliente pago = pagoDe(clienteId, pagoId);
        byte[] contenido = Adjuntos.leer(archivo);
        String tipo = Adjuntos.validar(archivo, contenido);
        return respuesta(adjuntos.save(new DocumentoAdjunto(pago, null, Adjuntos.nombre(archivo), tipo, contenido,
                sesion.usuarioId(), Fechas.ahora())));
    }

    @Transactional
    public DevolucionResponse registrarDevolucion(Integer clienteId, Integer devolucionId, String medio,
            String referencia, Sesion sesion) {
        DevolucionCredito devolucion = devoluciones.paraActualizar(devolucionId)
                .filter(d -> d.getCliente().getId().equals(clienteId))
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la devolución " + devolucionId));
        devolucion.registrar(medio, vacioANulo(referencia), sesion.usuarioId(), Fechas.ahora());
        return respuesta(devolucion);
    }

    @Transactional
    public AdjuntoResponse adjuntarADevolucion(Integer clienteId, Integer devolucionId, MultipartFile archivo,
            Sesion sesion) {
        DevolucionCredito devolucion = devolucionDe(clienteId, devolucionId);
        byte[] contenido = Adjuntos.leer(archivo);
        String tipo = Adjuntos.validar(archivo, contenido);
        return respuesta(adjuntos.save(new DocumentoAdjunto(null, devolucion, Adjuntos.nombre(archivo), tipo, contenido,
                sesion.usuarioId(), Fechas.ahora())));
    }

    private DevolucionCredito devolucionDe(Integer clienteId, Integer devolucionId) {
        return devoluciones.findById(devolucionId).filter(d -> d.getCliente().getId().equals(clienteId))
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la devolución " + devolucionId));
    }

    @Transactional(readOnly = true)
    public DocumentoAdjunto documento(Integer clienteId, Integer documentoId) {
        return adjuntos.findById(documentoId)
                .filter(d -> (d.getPago() != null && d.getPago().getCliente().getId().equals(clienteId))
                        || (d.getDevolucion() != null && d.getDevolucion().getCliente().getId().equals(clienteId)))
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el documento " + documentoId));
    }

    /**
     * Un zip con los comprobantes de las ventas a crédito de la empresa en [desde, hasta] (días de Lima):
     * por cada factura y su nota de crédito, su XML firmado y su CDR si existen, y un resumen CSV.
     */
    @Transactional(readOnly = true)
    public byte[] descarga(Integer clienteId, LocalDate desde, LocalDate hasta) {
        cliente(clienteId);
        if (hasta.isBefore(desde) || ChronoUnit.DAYS.between(desde, hasta) + 1 > 31) {
            throw new ReglaDeNegocioException("El rango de la descarga es de un día a un mes (hasta 31 días)");
        }
        StringBuilder csv = new StringBuilder("fecha;comprobante;tipo;placa;kilometraje;combustibles;cantidad;unidad;total;"
                + "a_credito;estado_sunat\n");
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(salida)) {
            for (Venta venta : movimientos.ventasACredito(clienteId, desde.atStartOfDay(Fechas.ZONA).toOffsetDateTime(),
                    hasta.plusDays(1).atStartOfDay(Fechas.ZONA).toOffsetDateTime())) {
                String combustibles = venta.getDetalles().stream().map(d -> d.getProducto().getNombre()).distinct()
                        .collect(Collectors.joining(", "));
                String cantidad = venta.getDetalles().stream().map(VentaDetalle::getCantidad)
                        .reduce(BigDecimal.ZERO, BigDecimal::add).setScale(3, RoundingMode.HALF_UP).toPlainString();
                String unidad = venta.getDetalles().isEmpty() ? ""
                        : Producto.simbolo(venta.getDetalles().get(0).getProducto().getUnidad());
                for (Comprobante c : comprobantes.deVenta(venta.getId())) {
                    csv.append(String.join(";", Fechas.enPeru(c.getFechaEmision()).toString(), c.numeroCompleto(),
                            "07".equals(c.getTipo()) ? "NOTA_CREDITO" : "01".equals(c.getTipo()) ? "FACTURA" : "BOLETA",
                            venta.getUnidad() == null ? "" : venta.getUnidad().getPlaca(),
                            venta.getKilometraje() == null ? "" : venta.getKilometraje().toString(), combustibles,
                            cantidad, unidad, c.getTotal().toPlainString(), venta.montoACredito().setScale(2).toPlainString(), c.getEstado()))
                            .append('\n');
                    archivos.findById(c.getId()).ifPresent(a -> {
                        agregar(zip, a.getNombre() + ".xml", a.getXml());
                        if (a.getCdr() != null) {
                            agregar(zip, "R-" + a.getNombre() + ".zip", a.getCdr());
                        }
                    });
                }
            }
            agregar(zip, "resumen.csv", csv.toString().getBytes(StandardCharsets.UTF_8));
        } catch (IOException error) {
            throw new IllegalStateException("No se pudo armar la descarga", error);
        }
        return salida.toByteArray();
    }

    private static void agregar(ZipOutputStream zip, String nombre, byte[] contenido) {
        try {
            zip.putNextEntry(new ZipEntry(nombre));
            zip.write(contenido);
            zip.closeEntry();
        } catch (IOException error) {
            throw new IllegalStateException("No se pudo armar la descarga", error);
        }
    }

    public String ruc(Integer clienteId) {
        return cliente(clienteId).getRuc();
    }

    // ---------- apoyo ----------

    PagoCliente pagoDe(Integer clienteId, Integer pagoId) {
        return pagos.findById(pagoId).filter(p -> p.getCliente().getId().equals(clienteId))
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el pago " + pagoId));
    }

    private Cliente cliente(Integer id) {
        return clientes.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe el cliente " + id));
    }

    private CargoCredito cargo(Venta venta, BigDecimal monto) {
        if (venta == null) {
            return new CargoCredito(null, null, null, null, null, null, null, monto, false);
        }
        Comprobante comprobante = comprobantes.deVenta(venta.getId()).stream()
                .filter(c -> !"07".equals(c.getTipo())).reduce((primero, segundo) -> segundo).orElse(null);
        String combustibles = venta.getDetalles().stream().map(d -> d.getProducto().getNombre()).distinct()
                .collect(Collectors.joining(", "));
        return new CargoCredito(venta.getId(), Fechas.enPeru(venta.getFechaHora()),
                comprobante == null ? null : comprobante.numeroCompleto(), comprobante == null ? null : comprobante.getEstado(),
                venta.getUnidad() == null ? null : venta.getUnidad().getPlaca(), venta.getKilometraje(), combustibles, monto,
                Venta.ANULADA.equals(venta.getEstado()));
    }

    PagoCreditoResponse respuesta(PagoCliente p) {
        List<Aplicacion> aplicado = movimientos.aplicacionesDe(p.getId()).stream()
                .map(m -> new Aplicacion(m.getPeriodo(), m.getMonto())).toList();
        return new PagoCreditoResponse(p.getId(), Fechas.enPeru(p.getFechaHora()), p.getMonto(), p.getMedioPago(),
                p.getReferencia(), p.getObservacion(), p.estaAnulado(), p.getAnuladoMotivo(),
                adjuntos.dePago(p.getId()).stream().map(this::respuesta).toList(), aplicado, null);
    }

    DevolucionResponse respuesta(DevolucionCredito d) {
        Comprobante comprobante = comprobantes.deVenta(d.getVenta().getId()).stream()
                .filter(c -> !"07".equals(c.getTipo())).findFirst().orElse(null);
        return new DevolucionResponse(d.getId(), d.getVenta().getId(),
                comprobante == null ? null : comprobante.numeroCompleto(), d.getMonto(), d.getEstado(),
                Fechas.enPeru(d.getCreadaEn()), d.getMedioPago(), d.getReferencia(), Fechas.enPeru(d.getDevueltaEn()),
                adjuntos.deDevolucion(d.getId()).stream().map(this::respuesta).toList());
    }

    AdjuntoResponse respuesta(DocumentoAdjunto d) {
        return new AdjuntoResponse(d.getId(), d.getNombre(), d.getTipoContenido(), d.getContenido().length,
                Fechas.enPeru(d.getSubidoEn()));
    }

    static BigDecimal disponible(Cliente c) {
        return c.getLimiteCredito().subtract(c.getSaldoPendiente()).max(BigDecimal.ZERO).setScale(2);
    }

    private static LocalDate hoy() {
        return Fechas.ahora().atZoneSameInstant(Fechas.ZONA).toLocalDate();
    }

    private static BigDecimal cero() {
        return BigDecimal.ZERO.setScale(2);
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }
}
