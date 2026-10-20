package pe.edu.tecsup.grifo.despacho;

import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.despacho.dto.DespachoDtos.DespachoResponse;

/**
 * Consulta de los despachos de combustible (GRIFO-38). En la v2 los crea VentaService junto con
 * la venta; aquí solo se listan.
 */
@Service
public class DespachoService {

    private final DespachoRepository despachos;

    public DespachoService(DespachoRepository despachos) {
        this.despachos = despachos;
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
}
