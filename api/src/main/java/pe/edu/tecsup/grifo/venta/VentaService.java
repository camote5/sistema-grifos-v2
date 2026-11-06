package pe.edu.tecsup.grifo.venta;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.caja.CajaService;
import pe.edu.tecsup.grifo.caja.TurnoCaja;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.cliente.ClienteRepository;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.credito.LibroCredito;
import pe.edu.tecsup.grifo.credito.UnidadCliente;
import pe.edu.tecsup.grifo.credito.UnidadService;
import pe.edu.tecsup.grifo.despacho.Despacho;
import pe.edu.tecsup.grifo.despacho.DespachoRepository;
import pe.edu.tecsup.grifo.documento.VerificacionDocumentos;
import pe.edu.tecsup.grifo.documento.VerificacionDocumentos.Verificacion;
import pe.edu.tecsup.grifo.facturacion.Comprobante;
import pe.edu.tecsup.grifo.facturacion.ComprobanteRepository;
import pe.edu.tecsup.grifo.facturacion.ComprobanteService;
import pe.edu.tecsup.grifo.facturacion.ConfiguracionFacturacion;
import pe.edu.tecsup.grifo.facturacion.DatosCliente;
import pe.edu.tecsup.grifo.facturacion.DocumentoCliente;
import pe.edu.tecsup.grifo.facturacion.Montos;
import pe.edu.tecsup.grifo.facturacion.TipoComprobante;
import pe.edu.tecsup.grifo.facturacion.dto.ComprobanteDtos.ComprobanteResponse;
import pe.edu.tecsup.grifo.isla.Isla;
import pe.edu.tecsup.grifo.isla.Manguera;
import pe.edu.tecsup.grifo.isla.MangueraRepository;
import pe.edu.tecsup.grifo.producto.PrecioProductoRepository;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.terminal.Terminal;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.trabajador.Trabajador;
import pe.edu.tecsup.grifo.trabajador.TrabajadorRepository;
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.ClienteRequest;
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.ItemRequest;
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.PagoRequest;
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.VentaRequest;
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.VentaResponse;

/**
 * Ventas desde la terminal (docs/v2/backend.md 4.3). Primero se guarda todo en una sola
 * transacción —despachos, venta, detalle, pagos, crédito del cliente y comprobante con su
 * número— y recién después se intenta el envío a SUNAT. Si algo falla, no se guarda nada.
 */
@Service
public class VentaService {

    private final VentaRepository ventas;
    private final CajaService cajas;
    private final TerminalService terminales;
    private final TrabajadorRepository trabajadores;
    private final MangueraRepository mangueras;
    private final PrecioProductoRepository precios;
    private final DespachoRepository despachos;
    private final ClienteRepository clientes;
    private final ComprobanteService emision;
    private final ComprobanteRepository comprobantes;
    private final ConfiguracionFacturacion config;
    private final VerificacionDocumentos verificacion;
    private final UnidadService unidades;
    private final LibroCredito libro;

    public VentaService(VentaRepository ventas, CajaService cajas, TerminalService terminales,
            TrabajadorRepository trabajadores, MangueraRepository mangueras, PrecioProductoRepository precios,
            DespachoRepository despachos, ClienteRepository clientes, ComprobanteService emision,
            ComprobanteRepository comprobantes, ConfiguracionFacturacion config,
            VerificacionDocumentos verificacion, UnidadService unidades, LibroCredito libro) {
        this.ventas = ventas;
        this.cajas = cajas;
        this.terminales = terminales;
        this.trabajadores = trabajadores;
        this.mangueras = mangueras;
        this.precios = precios;
        this.despachos = despachos;
        this.clientes = clientes;
        this.emision = emision;
        this.comprobantes = comprobantes;
        this.config = config;
        this.verificacion = verificacion;
        this.unidades = unidades;
        this.libro = libro;
    }

    /** nueva es false si el uuid ya estaba registrado: se devuelve esa venta y no se duplica. */
    public record Registro(Long ventaId, Long comprobanteId, boolean nueva) {
    }

    @Transactional
    public Registro registrar(VentaRequest solicitud, Sesion sesion) {
        var existente = ventas.findByUuid(solicitud.uuid());
        if (existente.isPresent()) {
            Venta venta = existente.get();
            if (!venta.getCaja().getOperador().getId().equals(sesion.usuarioId())) {
                throw new DatoDuplicadoException("Ya existe otra venta con ese identificador");
            }
            return new Registro(venta.getId(),
                    comprobantes.vigenteDeVenta(venta.getId()).map(Comprobante::getId).orElse(null), false);
        }

        SesionTerminal enTerminal = terminales.sesionVigente(sesion);
        Terminal terminal = enTerminal.getTerminal();
        terminal.getEstacion().verificarQueNoEsteBloqueada();
        TurnoCaja caja = cajas.abiertaParaVender(sesion.usuarioId())
                .orElseThrow(() -> new ReglaDeNegocioException("Abre tu caja antes de vender"));
        if (!caja.getEstacion().getId().equals(terminal.getEstacion().getId())) {
            throw new ReglaDeNegocioException("Tu caja abierta es de la estación " + caja.getEstacion().getCodigo()
                    + "; pide que la cierren antes de vender en " + terminal.getEstacion().getCodigo());
        }
        Trabajador trabajador = trabajadores.buscarPorUsuario(sesion.usuarioId())
                .filter(Trabajador::estaActivo)
                .orElseThrow(() -> new ReglaDeNegocioException(
                        "Tu usuario no está vinculado a un trabajador activo; pide al administrador que lo vincule"));
        OffsetDateTime ahora = Fechas.ahora();

        // 1. Despachos: precio vigente ahora; galones o importe.
        List<Despacho> lineas = new ArrayList<>();
        Montos.Desglose suma = Montos.CERO;
        for (ItemRequest item : solicitud.items()) {
            Despacho despacho = despachar(item, terminal, trabajador, ahora);
            lineas.add(despacho);
            suma = suma.sumar(Montos.desglosar(despacho.getMonto(), config.tasaIgv()));
        }
        BigDecimal total = suma.total();

        // 2. Pagos y crédito.
        BigDecimal aCredito = validarPagos(solicitud.pagos(), total);
        Cliente clienteCredito = null;
        DatosCliente datos;
        if (aCredito.signum() > 0) {
            if (solicitud.clienteCreditoId() == null) {
                throw new ReglaDeNegocioException("Para vender a crédito elige el cliente");
            }
            clienteCredito = clientes.paraActualizar(solicitud.clienteCreditoId())
                    .orElseThrow(() -> new RecursoNoEncontradoException(
                            "No existe el cliente " + solicitud.clienteCreditoId()));
            if (!TipoComprobante.FACTURA.name().equals(solicitud.comprobante())) {
                throw new ReglaDeNegocioException("Una venta a crédito se emite con factura");
            }
            if (!Cliente.LINEA_ACTIVA.equals(clienteCredito.getEstadoLinea())) {
                throw new ReglaDeNegocioException("La línea de crédito de " + clienteCredito.getRazonSocial() + " está "
                        + clienteCredito.getEstadoLinea().toLowerCase() + ": " + clienteCredito.getEstadoMotivo());
            }
            datos = new DatosCliente(DocumentoCliente.RUC, clienteCredito.getRuc(), clienteCredito.getRazonSocial(),
                    clienteCredito.getDireccion());
        } else {
            if (solicitud.clienteCreditoId() != null) {
                throw new ReglaDeNegocioException("El cliente de crédito solo se indica con un pago a CREDITO");
            }
            datos = datosDe(solicitud.cliente());
        }

        // 2b. Empresa con línea de crédito: placa del padrón y kilometraje con cualquier medio de pago; los
        // combustibles permitidos, los topes y el disponible se validan sobre la parte a crédito.
        Cliente empresa = clienteCredito != null ? clienteCredito : empresaConLinea(datos);
        UnidadCliente unidad = null;
        if (empresa != null) {
            if (solicitud.unidadId() == null) {
                throw new ReglaDeNegocioException("Elige la placa de la unidad de " + empresa.getRazonSocial());
            }
            unidad = unidades.paraVender(empresa, solicitud.unidadId());
            if (solicitud.kilometraje() == null || solicitud.kilometraje() < 0) {
                throw new ReglaDeNegocioException("Indica el kilometraje");
            }
            if (clienteCredito != null) {
                validarLimites(unidad, lineas, aCredito, ahora);
                clienteCredito.cargar(aCredito);
            }
        } else if (solicitud.unidadId() != null || solicitud.kilometraje() != null) {
            throw new ReglaDeNegocioException("La placa y el kilometraje solo van con una empresa con línea de crédito");
        }

        // 3. Documento verificado con RENIEC o SUNAT y reglas del comprobante.
        TipoComprobante tipo = TipoComprobante.valueOf(solicitud.comprobante());
        datos = verificar(tipo, datos);
        validarComprobante(tipo, datos, total);

        // 4. Venta, detalle, pagos y comprobante con su número.
        Venta venta = new Venta(solicitud.uuid(), caja, terminal, clienteCredito, ahora, suma.gravada(), suma.igv(),
                total);
        if (unidad != null) {
            venta.asignarUnidad(unidad, solicitud.kilometraje());
        }
        lineas.forEach(d -> venta.agregar(new VentaDetalle(venta, d)));
        solicitud.pagos().forEach(p -> venta.agregar(new PagoVenta(venta, p.medio(),
                p.monto().setScale(2, RoundingMode.UNNECESSARY), vacioANulo(p.referencia()))));
        ventas.save(venta);
        if (clienteCredito != null) {
            libro.consumo(clienteCredito, venta, aCredito, ahora);
        }
        Comprobante comprobante = emision.emitir(venta, tipo, datos, caja.getEstacion().getId(), sesion.usuarioId(),
                ahora);
        return new Registro(venta.getId(), comprobante.getId(), true);
    }

    /** La empresa con línea de crédito de un RUC, si la tiene (aunque la línea esté suspendida). */
    private Cliente empresaConLinea(DatosCliente datos) {
        if (datos == null || datos.tipo() != DocumentoCliente.RUC || datos.numero() == null) {
            return null;
        }
        return clientes.findByRuc(datos.numero()).filter(Cliente::estaActivo).orElse(null);
    }

    /** Capa 2: combustibles permitidos, tope por carga y tope del día de la unidad, sobre la parte a crédito. */
    private void validarLimites(UnidadCliente unidad, List<Despacho> lineas, BigDecimal aCredito, OffsetDateTime ahora) {
        for (Despacho d : lineas) {
            if (!unidad.puedeCargar(d.getTanque().getProducto())) {
                throw new ReglaDeNegocioException("La placa " + unidad.getPlaca() + " no puede cargar "
                        + d.getTanque().getProducto().getNombre());
            }
        }
        if (unidad.getTopePorCarga() != null && aCredito.compareTo(unidad.getTopePorCarga()) > 0) {
            throw new ReglaDeNegocioException("El tope por carga de " + unidad.getPlaca() + " es S/ "
                    + unidad.getTopePorCarga().setScale(2).toPlainString());
        }
        if (unidad.getTopePorDia() != null) {
            BigDecimal cargado = libro.consumoDelDia(unidad.getId(), ahora.atZoneSameInstant(Fechas.ZONA).toLocalDate());
            if (cargado.add(aCredito).compareTo(unidad.getTopePorDia()) > 0) {
                BigDecimal quedan = unidad.getTopePorDia().subtract(cargado).max(BigDecimal.ZERO).setScale(2);
                throw new ReglaDeNegocioException("A " + unidad.getPlaca() + " le quedan S/ " + quedan.toPlainString()
                        + " de su tope del día");
            }
        }
    }

    @Transactional(readOnly = true)
    public VentaResponse buscar(Long id, Sesion sesion) {
        Venta venta = ventas.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe la venta " + id));
        if ("OPERADOR".equals(sesion.rol()) && !venta.getCaja().getOperador().getId().equals(sesion.usuarioId())) {
            throw new AccesoDenegadoException("Solo puedes ver tus ventas");
        }
        return respuesta(venta);
    }

    /** Ventas de un día (hoy si no se indica). Un operador solo ve las suyas. */
    @Transactional(readOnly = true)
    public List<VentaResponse> listar(LocalDate fecha, Integer cajaId, Short estacionId, Sesion sesion) {
        LocalDate dia = fecha != null ? fecha : LocalDate.now(Fechas.ZONA);
        OffsetDateTime desde = dia.atStartOfDay(Fechas.ZONA).toOffsetDateTime();
        Integer operador = "OPERADOR".equals(sesion.rol()) ? sesion.usuarioId() : null;
        return ventas.buscar(desde, desde.plusDays(1), cajaId, estacionId, operador).stream()
                .map(this::respuesta).toList();
    }

    // ---------- reglas ----------

    private Despacho despachar(ItemRequest item, Terminal terminal, Trabajador trabajador, OffsetDateTime ahora) {
        if ((item.galones() == null) == (item.importe() == null)) {
            throw new ReglaDeNegocioException("En cada despacho indica los galones o el importe, no ambos");
        }
        Manguera manguera = mangueraDe(item.mangueraId(), terminal);
        Producto producto = manguera.getTanque().getProducto();
        BigDecimal precio = precios.buscarVigenteEn(producto.getId(), ahora)
                .orElseThrow(() -> new ReglaDeNegocioException(
                        "El producto " + producto.getNombre() + " no tiene precio vigente"))
                .getPrecio();
        BigDecimal galones;
        BigDecimal importe;
        if (item.galones() != null) {
            galones = item.galones().setScale(3, RoundingMode.UNNECESSARY);
            importe = galones.multiply(precio).setScale(2, RoundingMode.HALF_UP);
        } else {
            importe = item.importe().setScale(2, RoundingMode.UNNECESSARY);
            galones = importe.divide(precio, 3, RoundingMode.HALF_UP);
        }
        if (galones.signum() == 0 || importe.signum() == 0) {
            throw new ReglaDeNegocioException("El despacho es tan pequeño que redondea a cero");
        }
        return despachos.save(new Despacho(UUID.randomUUID(), manguera, trabajador, ahora, galones, precio, importe,
                ahora));
    }

    /** La manguera debe estar operativa, ser de la estación de la terminal y, si la terminal es de playa, de su isla. */
    private Manguera mangueraDe(Integer id, Terminal terminal) {
        Manguera manguera = mangueras.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la manguera " + id));
        Isla isla = manguera.getSurtidor().getIsla();
        String nombre = "La manguera " + manguera.getNumero() + " del surtidor " + manguera.getSurtidor().getCodigo();
        if (!isla.getEstacion().getId().equals(terminal.getEstacion().getId())) {
            throw new ReglaDeNegocioException(nombre + " no es de la estación " + terminal.getEstacion().getCodigo());
        }
        if (terminal.getIsla() != null && !terminal.getIsla().getId().equals(isla.getId())) {
            throw new ReglaDeNegocioException(nombre + " es de la isla " + isla.getCodigo()
                    + "; esta terminal atiende la isla " + terminal.getIsla().getCodigo());
        }
        if (!manguera.estaActiva() || !manguera.getSurtidor().estaActivo() || !isla.estaActiva()
                || !manguera.getTanque().estaActivo()) {
            throw new ReglaDeNegocioException(nombre + " está fuera de servicio");
        }
        return manguera;
    }

    /** Los pagos suman exactamente el total y no repiten medio. Devuelve lo pagado a crédito. */
    private static BigDecimal validarPagos(List<PagoRequest> pagos, BigDecimal total) {
        Set<String> medios = new HashSet<>();
        BigDecimal suma = BigDecimal.ZERO;
        BigDecimal aCredito = BigDecimal.ZERO;
        for (PagoRequest pago : pagos) {
            if (!medios.add(pago.medio())) {
                throw new ReglaDeNegocioException("El medio de pago " + pago.medio() + " está repetido");
            }
            suma = suma.add(pago.monto());
            if ("CREDITO".equals(pago.medio())) {
                aCredito = pago.monto();
            }
        }
        if (suma.compareTo(total) != 0) {
            throw new ReglaDeNegocioException("Los pagos suman S/ " + suma.setScale(2).toPlainString()
                    + " y la venta es de S/ " + total.toPlainString());
        }
        return aCredito;
    }

    /**
     * DNI y RUC se verifican (docs/v2/backend.md 4.10): el nombre y la dirección del comprobante
     * son los oficiales, no los que escribió el operador. Si el proveedor no responde y el documento
     * nunca se verificó, la factura espera y la boleta sale con el nombre escrito, PENDIENTE.
     */
    private DatosCliente verificar(TipoComprobante tipo, DatosCliente datos) {
        if (datos.tipo() != DocumentoCliente.DNI && datos.tipo() != DocumentoCliente.RUC) {
            return datos;
        }
        datos.tipo().validar(datos.numero());
        boolean esRuc = datos.tipo() == DocumentoCliente.RUC;
        String documento = (esRuc ? "El RUC " : "El DNI ") + datos.numero();
        Verificacion v = verificacion.verificar(datos.tipo(), datos.numero());
        return switch (v.estado()) {
            case VERIFICADO -> {
                if (esRuc && !v.rucActivo()) {
                    throw new ReglaDeNegocioException(documento + " figura en SUNAT como " + v.estadoSunat()
                            + "; no se le puede emitir comprobantes");
                }
                yield new DatosCliente(datos.tipo(), datos.numero(), v.nombre(),
                        v.direccion() != null ? v.direccion() : datos.direccion(), "VERIFICADO");
            }
            case NO_EXISTE -> throw new ReglaDeNegocioException(documento + " no existe en "
                    + (esRuc ? "SUNAT" : "RENIEC"));
            case SIN_SERVICIO -> {
                if (tipo == TipoComprobante.FACTURA) {
                    throw new ReglaDeNegocioException("No se pudo verificar el RUC con SUNAT; intenta de nuevo en "
                            + "un momento o emite una boleta");
                }
                yield new DatosCliente(datos.tipo(), datos.numero(), datos.nombre(), datos.direccion(), "PENDIENTE");
            }
            case NO_APLICA -> datos;
        };
    }

    /** Reglas del comprobante (a confirmar con el contador; el monto es configurable). */
    private void validarComprobante(TipoComprobante tipo, DatosCliente datos, BigDecimal total) {
        if (tipo == TipoComprobante.FACTURA && datos.tipo() != DocumentoCliente.RUC) {
            throw new ReglaDeNegocioException("La factura requiere el RUC del cliente");
        }
        if (datos.tipo() == DocumentoCliente.NINGUNO) {
            if (total.compareTo(config.montoBoletaIdentificada()) >= 0) {
                throw new ReglaDeNegocioException("Desde S/ " + config.montoBoletaIdentificada().toPlainString()
                        + " la boleta debe identificar al cliente");
            }
            return;
        }
        datos.tipo().validar(datos.numero());
        if (datos.nombre() == null || datos.nombre().isBlank()) {
            throw new ReglaDeNegocioException(tipo == TipoComprobante.FACTURA
                    ? "La factura requiere la razón social del cliente" : "Indica el nombre del cliente");
        }
    }

    private static DatosCliente datosDe(ClienteRequest cliente) {
        if (cliente == null || "NINGUNO".equals(cliente.tipoDocumento())) {
            return DatosCliente.SIN_DOCUMENTO;
        }
        return new DatosCliente(DocumentoCliente.valueOf(cliente.tipoDocumento()), vacioANulo(cliente.numero()),
                vacioANulo(cliente.nombre()), vacioANulo(cliente.direccion()));
    }

    private VentaResponse respuesta(Venta venta) {
        List<Comprobante> deLaVenta = comprobantes.deVenta(venta.getId());
        Comprobante principal = deLaVenta.stream()
                .filter(c -> !"07".equals(c.getTipo()) && !Comprobante.RECHAZADO.equals(c.getEstado()))
                .findFirst()
                .orElse(deLaVenta.isEmpty() ? null : deLaVenta.getFirst());
        return VentaResponse.de(venta, principal == null ? null : ComprobanteResponse.de(principal));
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }
}
