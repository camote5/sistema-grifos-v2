package pe.edu.tecsup.grifo.recepcion;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.inventario.StockService;
import pe.edu.tecsup.grifo.recepcion.dto.RecepcionDtos.RecepcionRequest;
import pe.edu.tecsup.grifo.recepcion.dto.RecepcionDtos.RecepcionResponse;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.tanque.Tanque;
import pe.edu.tecsup.grifo.tanque.TanqueRepository;

/** Recepción de cisternas: el combustible que entra a cada tanque (GRIFO-25). */
@Service
public class RecepcionService {

    private final RecepcionCisternaRepository recepciones;
    private final TanqueRepository tanques;
    private final StockService stock;

    public RecepcionService(RecepcionCisternaRepository recepciones, TanqueRepository tanques, StockService stock) {
        this.recepciones = recepciones;
        this.tanques = tanques;
        this.stock = stock;
    }

    /** Recepciones entre dos fechas, ambas incluidas; sin fechas, las de hoy. Filtro opcional por tanque. */
    @Transactional(readOnly = true)
    public List<RecepcionResponse> listar(LocalDate desde, LocalDate hasta, Integer tanqueId) {
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        LocalDate inicio = desde != null ? desde : (hasta != null ? hasta : hoy);
        LocalDate fin = hasta != null ? hasta : (desde != null ? desde : hoy);
        if (fin.isBefore(inicio)) {
            throw new ReglaDeNegocioException("La fecha final (" + fin + ") es anterior a la inicial (" + inicio + ")");
        }
        return recepciones.findByFechaHoraGreaterThanEqualAndFechaHoraLessThanOrderByFechaHoraDesc(
                        inicio.atStartOfDay(Fechas.ZONA).toOffsetDateTime(),
                        fin.plusDays(1).atStartOfDay(Fechas.ZONA).toOffsetDateTime()).stream()
                .filter(r -> tanqueId == null || r.getTanque().getId().equals(tanqueId))
                .map(RecepcionResponse::de)
                .toList();
    }

    @Transactional(readOnly = true)
    public RecepcionResponse buscar(Integer id) {
        return RecepcionResponse.de(recepciones.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la recepción " + id)));
    }

    @Transactional
    public RecepcionResponse registrar(RecepcionRequest solicitud, Integer usuarioId) {
        Tanque tanque = tanques.findById(solicitud.tanqueId())
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el tanque " + solicitud.tanqueId()));
        if (!tanque.estaActivo()) {
            throw new ReglaDeNegocioException("El tanque " + tanque.getCodigo() + " está inactivo");
        }
        OffsetDateTime ahora = Fechas.ahora();
        OffsetDateTime fechaHora = solicitud.fechaHora() != null ? solicitud.fechaHora() : ahora;
        if (fechaHora.isAfter(ahora)) {
            throw new ReglaDeNegocioException("No se pueden registrar recepciones con fecha futura");
        }
        // Una cisterna puede descargar en varios tanques con la misma guía, pero no dos veces en el mismo.
        String guia = solicitud.guiaRemision().trim().toUpperCase();
        if (recepciones.existsByTanqueIdAndGuiaRemision(tanque.getId(), guia)) {
            throw new DatoDuplicadoException("La guía " + guia + " ya se registró en el tanque " + tanque.getCodigo());
        }
        // GRIFO-26: lo que entra no puede superar el espacio libre que deja el stock actual.
        BigDecimal espacioLibre = stock.calcularStock(tanque.getId()).espacioLibreGal();
        if (solicitud.volumenGal().compareTo(espacioLibre) > 0) {
            String u = " " + Producto.simbolo(tanque.getProducto().getUnidad());  // la unidad del combustible
            throw new ReglaDeNegocioException("La recepción de " + texto(solicitud.volumenGal())
                    + u + " supera el espacio libre del tanque " + tanque.getCodigo() + " ("
                    + texto(espacioLibre) + u + ")");
        }
        return RecepcionResponse.de(recepciones.save(
                new RecepcionCisterna(tanque, guia, solicitud.volumenGal(), fechaHora, usuarioId)));
    }

    /** 1000.000 y 1000 se muestran igual en los mensajes: 1000. */
    private static String texto(BigDecimal numero) {
        return numero.stripTrailingZeros().toPlainString();
    }
}
