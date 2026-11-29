package pe.edu.tecsup.grifo.venta;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.aviso.EventosDeOperacion;
import pe.edu.tecsup.grifo.caja.CajaService;
import pe.edu.tecsup.grifo.caja.TurnoCaja;
import pe.edu.tecsup.grifo.cliente.Cliente;
import pe.edu.tecsup.grifo.cliente.ClienteRepository;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.comun.Cursor;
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
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.Cotizacion;
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.CotizacionRequest;
import pe.edu.tecsup.grifo.venta.dto.VentaDtos.ItemCotizado;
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
    private final JdbcTemplate jdbc;
    private final ApplicationEventPublisher eventos;
    private final ConfiguracionVenta configVenta;

    public VentaService(VentaRepository ventas, CajaService cajas, TerminalService terminales,
            TrabajadorRepository trabajadores, MangueraRepository mangueras, PrecioProductoRepository precios,
            DespachoRepository despachos, ClienteRepository clientes, ComprobanteService emision,
            ComprobanteRepository comprobantes, ConfiguracionFacturacion config,
            VerificacionDocumentos verificacion, UnidadService unidades, LibroCredito libro,
            JdbcTemplate jdbc, ApplicationEventPublisher eventos, ConfiguracionVenta configVenta) {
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
        this.jdbc = jdbc;
        this.eventos = eventos;
        this.configVenta = configVenta;
    }

    /** nueva es false si el uuid ya estaba registrado: se devuelve esa venta y no se duplica. */
    public record Registro(Long ventaId, Long comprobanteId, boolean nueva) {
    }

    @Transactional
    public Registro registrar(VentaRequest solicitud, Sesion sesion) {
        // Dos envíos simultáneos del mismo uuid: el segundo espera aquí al commit del primero y lo encuentra.
        UUID uuid = solicitud.uuid();
        jdbc.query("SELECT pg_advisory_xact_lock(?)", rs -> {
        }, uuid.getMostSignificantBits() ^ uuid.getLeastSignificantBits());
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

        // 1. Cada despacho al precio vigente ahora; galones o importe. Todavía no se guarda nada.
        List<Calculo> calculos = new ArrayList<>();
        Montos.Desglose suma = Montos.CERO;
        for (ItemRequest item : solicitud.items()) {
            Calculo c = calcular(item, terminal, ahora);
            calculos.add(c);
            suma = suma.sumar(Montos.desglosar(c.importe(), config.tasaIgv()));
        }
        BigDecimal total = suma.total();

        // 2. Pagos, venta parecida y crédito.
        BigDecimal aCredito = validarPagos(solicitud.pagos(), total);
        // Solo se pregunta a quien sabe confirmar (confirmaParecida: false). Sin el campo es un cliente que no conoce
        // la confirmación (una terminal sin recargar): un 409 la bloquearía, así que se guarda sin marcar.
        boolean confirmoParecida = false;
        if (solicitud.confirmaParecida() != null) {
            VentaParecidaException.Parecida parecida = buscarParecida(caja, calculos, solicitud.pagos(), ahora);
            if (parecida != null) {
                if (!solicitud.confirmaParecida()) {
                    throw new VentaParecidaException(parecida);
                }
                confirmoParecida = true;
            }
        }
        List<Despacho> lineas = new ArrayList<>();
        for (Calculo c : calculos) {
            lineas.add(despachos.save(new Despacho(UUID.randomUUID(), c.manguera(), trabajador, ahora, c.galones(),
                    c.precio(), c.importe(), ahora)));
        }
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
                String motivo = clienteCredito.getEstadoMotivo();
                throw new ReglaDeNegocioException("La línea de crédito de " + clienteCredito.getRazonSocial() + " está "
                        + clienteCredito.getEstadoLinea().toLowerCase()
                        + (motivo == null || motivo.isBlank() ? "" : ": " + motivo));
            }
            datos = new DatosCliente(DocumentoCliente.RUC, clienteCredito.getRuc(), clienteCredito.getRazonSocial(),
                    clienteCredito.getDireccion());
        } else {
            if (solicitud.clienteCreditoId() != null) {
                throw new ReglaDeNegocioException("El cliente de crédito solo se indica con un pago a CREDITO");
            }
            datos = datosDe(solicitud.cliente());
        }

        // 2b. Venta a crédito: placa del padrón y kilometraje, combustibles permitidos, topes y disponible. Al
        // contado, una empresa con línea es un cliente más: su deuda o su línea no frenan la venta del momento.
        UnidadCliente unidad = null;
        if (clienteCredito != null) {
            if (solicitud.unidadId() == null) {
                throw new ReglaDeNegocioException("Elige la placa de la unidad de " + clienteCredito.getRazonSocial());
            }
            unidad = unidades.paraVender(clienteCredito, solicitud.unidadId());
            if (solicitud.kilometraje() == null || solicitud.kilometraje() < 0) {
                throw new ReglaDeNegocioException("Indica el kilometraje");
            }
            validarLimites(unidad, lineas, aCredito, ahora);
            clienteCredito.cargar(aCredito);
        } else if (solicitud.unidadId() != null || solicitud.kilometraje() != null) {
            throw new ReglaDeNegocioException("La placa y el kilometraje solo van con una venta a crédito");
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
        if (confirmoParecida) {
            venta.confirmarParecida();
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
        // Se avisa al administrador tras el commit; una venta repetida (arriba) no vuelve a avisar.
        String medio = solicitud.pagos().size() > 1 ? "MIXTO" : solicitud.pagos().getFirst().medio();
        eventos.publishEvent(new EventosDeOperacion.VentaRegistrada(venta.getId(), caja.getEstacion().getId(),
                terminal.getIsla() != null ? terminal.getIsla().getId().intValue() : null, caja.getId(), total, medio));
        return new Registro(venta.getId(), comprobante.getId(), true);
    }

    /** Capa 2: combustibles permitidos, tope por carga y tope del día de la unidad, sobre lo cargado a crédito. */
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

    /** Una parte de la lista de ventas y el cursor para pedir la siguiente (nulo si no hay más). */
    public record Parte(List<VentaResponse> ventas, Cursor siguiente) {
    }

    /**
     * Ventas de un día (si no se indica, el del cursor o hoy). Un operador solo ve las suyas. Con límite devuelve esa
     * cantidad, las más nuevas primero, y el cursor de la siguiente parte si quedan más; antesDe es el
     * cursor de la parte anterior.
     */
    @Transactional(readOnly = true)
    public Parte listar(LocalDate fecha, Integer cajaId, Short estacionId, Integer limite, Cursor antesDe,
            Sesion sesion) {
        Integer operador = "OPERADOR".equals(sesion.rol()) ? sesion.usuarioId() : null;
        OffsetDateTime enCursor = null;
        if (antesDe != null) {
            try {
                enCursor = OffsetDateTime.parse(antesDe.clave());
            } catch (DateTimeParseException e) {
                throw new ReglaDeNegocioException(Cursor.INVALIDO);
            }
        }
        // Sin fecha, el día del cursor: una lista abierta antes de la medianoche sigue en su día.
        LocalDate dia = fecha != null ? fecha
                : enCursor != null ? Cursor.diaReciente(enCursor) : LocalDate.now(Fechas.ZONA);
        OffsetDateTime desde = dia.atStartOfDay(Fechas.ZONA).toOffsetDateTime();
        OffsetDateTime hasta = desde.plusDays(1);
        // Sin cursor, "antes de el final del día" equivale a no acotar.
        OffsetDateTime antesDeFecha = hasta;
        long antesDeId = Long.MAX_VALUE;
        if (enCursor != null) {
            antesDeFecha = enCursor;
            // Un cursor verdadero cae dentro del día pedido; uno alterado no debe llegar a la base.
            if (antesDeFecha.isBefore(desde) || antesDeFecha.isAfter(hasta)) {
                throw new ReglaDeNegocioException(Cursor.INVALIDO);
            }
            antesDeId = antesDe.id();
        }
        // Pide una fila de más: si llega, hay otra parte.
        Limit tope = limite == null ? Limit.unlimited() : Limit.of(limite + 1);
        List<Venta> filas = ventas.buscar(desde, hasta, cajaId, estacionId, operador, antesDeFecha, antesDeId, tope);
        Cursor siguiente = null;
        if (limite != null && filas.size() > limite) {
            filas = filas.subList(0, limite);
            Venta ultima = filas.getLast();
            siguiente = new Cursor(ultima.getFechaHora().toString(), ultima.getId());
        }
        List<Long> idsDeVentas = filas.stream().map(Venta::getId).toList();
        if (!idsDeVentas.isEmpty()) {
            ventas.conDetalle(idsDeVentas);
        }
        Map<Long, List<Comprobante>> porVenta = comprobantes.deVentas(idsDeVentas)
                .stream().collect(Collectors.groupingBy(c -> c.getVenta().getId()));
        List<VentaResponse> respuestas = filas.stream()
                .map(v -> respuesta(v, porVenta.getOrDefault(v.getId(), List.of()))).toList();
        return new Parte(respuestas, siguiente);
    }

    // ---------- reglas ----------

    /**
     * La venta no anulada más reciente de la misma caja, de los últimos grifo.venta.parecida-segundos, con las mismas
     * líneas (manguera e importe, sin importar el orden) y los mismos pagos (medio y monto); nulo si no hay.
     */
    private VentaParecidaException.Parecida buscarParecida(TurnoCaja caja, List<Calculo> calculos,
            List<PagoRequest> pagos, OffsetDateTime ahora) {
        if (configVenta.parecidaSegundos() == 0) {
            return null;
        }
        List<String> lineas = calculos.stream().map(c -> c.manguera().getId() + "|" + c.importe().toPlainString())
                .sorted().toList();
        List<String> medios = pagos.stream().map(p -> p.medio() + "|" + p.monto().setScale(2).toPlainString())
                .sorted().toList();
        for (Venta anterior : ventas.recientesDeCaja(caja.getId(), ahora.minusSeconds(configVenta.parecidaSegundos()))) {
            List<String> lineasDe = anterior.getDetalles().stream()
                    .map(d -> d.getDespacho().getManguera().getId() + "|" + d.getImporte().toPlainString()).sorted()
                    .toList();
            List<String> mediosDe = anterior.getPagos().stream()
                    .map(p -> p.getMedioPago() + "|" + p.getMonto().toPlainString()).sorted().toList();
            if (lineasDe.equals(lineas) && mediosDe.equals(medios)) {
                String numero = comprobantes.vigenteDeVenta(anterior.getId()).map(Comprobante::numeroCompleto)
                        .orElse(null);
                return new VentaParecidaException.Parecida(anterior.getId(), numero,
                        anterior.getFechaHora(), anterior.getTotal(),
                        Math.max(0, Duration.between(anterior.getFechaHora(), ahora).toSeconds()));
            }
        }
        return null;
    }

    /** Lo que sale de cobrar un despacho al precio vigente: la venta y la cotización lo calculan aquí, una sola vez. */
    private record Calculo(Manguera manguera, Producto producto, BigDecimal precio, BigDecimal galones,
            BigDecimal importe) {
    }

    private Calculo calcular(ItemRequest item, Terminal terminal, OffsetDateTime ahora) {
        if ((item.galones() == null) == (item.importe() == null)) {
            throw new ReglaDeNegocioException("En cada despacho indica los galones o el importe, no ambos");
        }
        Manguera manguera = mangueraDe(item.mangueraId(), terminal);
        Producto producto = manguera.getTanque().getProducto();
        BigDecimal precio = precios.buscarVigenteEn(producto.getId(), terminal.getEstacion().getId(), ahora)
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
        return new Calculo(manguera, producto, precio, galones, importe);
    }

    /**
     * Cuánto costaría lo que se va a vender, con el precio de ahora y las reglas de la venta. No guarda nada: la
     * terminal lo pide para mostrar el total sin calcular dinero en el navegador.
     */
    @Transactional(readOnly = true)
    public Cotizacion cotizar(CotizacionRequest solicitud, Sesion sesion) {
        Terminal terminal = terminales.sesionVigente(sesion).getTerminal();
        OffsetDateTime ahora = Fechas.ahora();
        List<ItemCotizado> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        for (ItemRequest item : solicitud.items()) {
            Calculo c = calcular(item, terminal, ahora);
            items.add(new ItemCotizado(c.manguera().getId(), c.producto().getId(), c.producto().getNombre(),
                    c.producto().getUnidad(), c.precio(), c.galones(), c.importe()));
            total = total.add(c.importe());
        }
        return new Cotizacion(items, total);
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

    private static boolean aCreditoEnLista(List<PagoRequest> pagos) {
        return pagos.stream().anyMatch(p -> "CREDITO".equals(p.medio()));
    }

    /**
     * Los pagos suman exactamente el total y no repiten medio; un pago a crédito va solo, por el total.
     * Devuelve lo pagado a crédito.
     */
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
        if (aCreditoEnLista(pagos) && pagos.size() > 1) {
            throw new ReglaDeNegocioException("Una venta a crédito se paga entera a crédito");
        }
        if (suma.compareTo(total) != 0) {
            throw new ReglaDeNegocioException("Los pagos suman S/ " + suma.setScale(2).toPlainString()
                    + " y la venta es de S/ " + total.toPlainString(), "PAGOS_NO_SUMAN");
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
        return respuesta(venta, comprobantes.deVenta(venta.getId()));
    }

    private VentaResponse respuesta(Venta venta, List<Comprobante> deLaVenta) {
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
