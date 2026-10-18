package pe.edu.tecsup.grifo.inventario;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.inventario.dto.MedicionDtos.MedicionRequest;
import pe.edu.tecsup.grifo.inventario.dto.MedicionDtos.MedicionResponse;
import pe.edu.tecsup.grifo.tanque.Tanque;
import pe.edu.tecsup.grifo.tanque.TanqueRepository;

/** Mediciones físicas de los tanques (GRIFO-27): la base para calcular la merma. */
@Service
public class MedicionService {

    private final MedicionTanqueRepository mediciones;
    private final TanqueRepository tanques;

    public MedicionService(MedicionTanqueRepository mediciones, TanqueRepository tanques) {
        this.mediciones = mediciones;
        this.tanques = tanques;
    }

    /** Mediciones entre dos fechas, ambas incluidas; sin fechas, las de hoy. Filtro opcional por tanque. */
    @Transactional(readOnly = true)
    public List<MedicionResponse> listar(LocalDate desde, LocalDate hasta, Integer tanqueId) {
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        LocalDate inicio = desde != null ? desde : (hasta != null ? hasta : hoy);
        LocalDate fin = hasta != null ? hasta : (desde != null ? desde : hoy);
        if (fin.isBefore(inicio)) {
            throw new ReglaDeNegocioException("La fecha final (" + fin + ") es anterior a la inicial (" + inicio + ")");
        }
        return mediciones.findByFechaHoraGreaterThanEqualAndFechaHoraLessThanOrderByFechaHoraDesc(
                        inicio.atStartOfDay(Fechas.ZONA).toOffsetDateTime(),
                        fin.plusDays(1).atStartOfDay(Fechas.ZONA).toOffsetDateTime()).stream()
                .filter(m -> tanqueId == null || m.getTanque().getId().equals(tanqueId))
                .map(MedicionResponse::de)
                .toList();
    }

    @Transactional
    public MedicionResponse registrar(MedicionRequest solicitud, Integer usuarioId) {
        Tanque tanque = tanques.findById(solicitud.tanqueId())
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el tanque " + solicitud.tanqueId()));
        if (solicitud.volumenGal().compareTo(tanque.getCapacidadGal()) > 0) {
            throw new ReglaDeNegocioException("La medición (" + texto(solicitud.volumenGal())
                    + " gal) supera la capacidad del tanque " + tanque.getCodigo() + " ("
                    + texto(tanque.getCapacidadGal()) + " gal)");
        }
        OffsetDateTime ahora = Fechas.ahora();
        OffsetDateTime fechaHora = solicitud.fechaHora() != null ? solicitud.fechaHora() : ahora;
        if (fechaHora.isAfter(ahora)) {
            throw new ReglaDeNegocioException("No se pueden registrar mediciones con fecha futura");
        }
        return MedicionResponse.de(mediciones.save(new MedicionTanque(tanque, fechaHora, solicitud.volumenGal(),
                MedicionTanque.MANUAL, usuarioId)));
    }

    private static String texto(BigDecimal numero) {
        return numero.stripTrailingZeros().toPlainString();
    }
}
