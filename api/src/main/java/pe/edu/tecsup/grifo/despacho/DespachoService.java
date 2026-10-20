package pe.edu.tecsup.grifo.despacho;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.despacho.dto.DespachoDtos.DespachoRequest;
import pe.edu.tecsup.grifo.despacho.dto.DespachoDtos.DespachoResponse;
import pe.edu.tecsup.grifo.isla.Manguera;
import pe.edu.tecsup.grifo.isla.MangueraRepository;
import pe.edu.tecsup.grifo.producto.PrecioProductoRepository;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.trabajador.Trabajador;
import pe.edu.tecsup.grifo.trabajador.TrabajadorRepository;

/** Despachos de combustible registrados desde la isla (GRIFO-38). */
@Service
public class DespachoService {

    /** Margen para relojes de celular algo adelantados: más allá, la hora se considera futura. */
    static final Duration TOLERANCIA_RELOJ = Duration.ofMinutes(5);

    /** El mayor monto que cabe en despacho.monto, numeric(12,2). */
    static final BigDecimal MONTO_MAXIMO = new BigDecimal("9999999999.99");

    private final DespachoRepository despachos;
    private final MangueraRepository mangueras;
    private final TrabajadorRepository trabajadores;
    private final PrecioProductoRepository precios;

    public DespachoService(DespachoRepository despachos, MangueraRepository mangueras,
            TrabajadorRepository trabajadores, PrecioProductoRepository precios) {
        this.despachos = despachos;
        this.mangueras = mangueras;
        this.trabajadores = trabajadores;
        this.precios = precios;
    }

    /** Despachos de un día (hoy si no se indica), con filtros opcionales por manguera y trabajador. */
    @Transactional(readOnly = true)
    public List<DespachoResponse> listar(LocalDate fecha, Integer mangueraId, Integer trabajadorId) {
        LocalDate dia = fecha != null ? fecha : LocalDate.now(Fechas.ZONA);
        return despachos.findByFechaHoraGreaterThanEqualAndFechaHoraLessThanOrderByFechaHoraDesc(
                        dia.atStartOfDay(Fechas.ZONA).toOffsetDateTime(),
                        dia.plusDays(1).atStartOfDay(Fechas.ZONA).toOffsetDateTime()).stream()
                .filter(d -> mangueraId == null || d.getManguera().getId().equals(mangueraId))
                .filter(d -> trabajadorId == null || d.getTrabajador().getId().equals(trabajadorId))
                .map(DespachoResponse::de)
                .toList();
    }

    @Transactional(readOnly = true)
    public DespachoResponse buscar(Long id) {
        return DespachoResponse.de(despachos.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el despacho " + id)));
    }

    /** Resultado del registro: nuevo es false si el uuid ya existía y se devolvió el guardado. */
    public record Registro(DespachoResponse despacho, boolean nuevo) {
    }

    /** Si el uuid ya se registró, devuelve el despacho guardado tal cual y no lo duplica. */
    @Transactional
    public Registro registrar(DespachoRequest solicitud, Integer usuarioId) {
        var existente = despachos.findByUuidDispositivo(solicitud.uuidDispositivo());
        if (existente.isPresent()) {
            return new Registro(DespachoResponse.de(existente.get()), false);
        }
        Trabajador trabajador = trabajadores.buscarPorUsuario(usuarioId)
                .orElseThrow(() -> new ReglaDeNegocioException(
                        "Tu usuario no está vinculado a un trabajador; pide al administrador que lo vincule"));
        if (!trabajador.estaActivo()) {
            throw new ReglaDeNegocioException("El trabajador " + trabajador.nombreCompleto() + " está inactivo");
        }
        Manguera manguera = mangueras.findById(solicitud.mangueraId())
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la manguera " + solicitud.mangueraId()));
        if (!manguera.estaActiva()) {
            throw new ReglaDeNegocioException("La manguera " + manguera.getNumero() + " del surtidor "
                    + manguera.getSurtidor().getCodigo() + " está inactiva");
        }
        OffsetDateTime ahora = Fechas.ahora();
        OffsetDateTime fechaHora = solicitud.fechaHora() != null ? solicitud.fechaHora() : ahora;
        if (fechaHora.isAfter(ahora.plus(TOLERANCIA_RELOJ))) {
            throw new ReglaDeNegocioException("La hora del despacho es futura; revisa la hora del celular");
        }
        Producto producto = manguera.getTanque().getProducto();
        BigDecimal precio = precios.buscarVigenteEn(producto.getId(), fechaHora)
                .orElseThrow(() -> new ReglaDeNegocioException(
                        "El producto " + producto.getNombre() + " no tenía precio vigente a esa hora"))
                .getPrecio();
        BigDecimal monto = solicitud.galones().multiply(precio).setScale(2, RoundingMode.HALF_UP);
        if (monto.signum() == 0) {
            throw new ReglaDeNegocioException("El despacho es tan pequeño que su monto redondea a S/ 0.00");
        }
        if (monto.compareTo(MONTO_MAXIMO) > 0) {
            throw new ReglaDeNegocioException("El monto del despacho supera el máximo permitido");
        }
        return new Registro(DespachoResponse.de(despachos.save(new Despacho(solicitud.uuidDispositivo(), manguera,
                trabajador, fechaHora, solicitud.galones(), precio, monto, ahora))), true);
    }
}
