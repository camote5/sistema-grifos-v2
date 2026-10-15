package pe.edu.tecsup.grifo.lectura;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.isla.Manguera;
import pe.edu.tecsup.grifo.isla.MangueraRepository;
import pe.edu.tecsup.grifo.lectura.dto.LecturaDtos.AperturaRequest;
import pe.edu.tecsup.grifo.lectura.dto.LecturaDtos.LecturaResponse;
import pe.edu.tecsup.grifo.turno.Turno;
import pe.edu.tecsup.grifo.turno.TurnoRepository;

/**
 * Lecturas de contómetro por manguera y turno (GRIFO-32).
 *
 * La regla "la lectura inicial no puede ser menor que la final del turno anterior" es GRIFO-33
 * y se agrega aparte.
 */
@Service
public class LecturaService {

    private final LecturaContometroRepository lecturas;
    private final MangueraRepository mangueras;
    private final TurnoRepository turnos;

    public LecturaService(LecturaContometroRepository lecturas, MangueraRepository mangueras,
            TurnoRepository turnos) {
        this.lecturas = lecturas;
        this.mangueras = mangueras;
        this.turnos = turnos;
    }

    /** Lecturas de un día (hoy si no se indica), con filtros opcionales por turno y manguera. */
    @Transactional(readOnly = true)
    public List<LecturaResponse> listar(LocalDate fecha, Short turnoId, Integer mangueraId) {
        LocalDate dia = fecha != null ? fecha : LocalDate.now(Fechas.ZONA);
        return lecturas.findByFechaOrderByTurnoIdAscMangueraIdAsc(dia).stream()
                .filter(l -> turnoId == null || l.getTurno().getId().equals(turnoId))
                .filter(l -> mangueraId == null || l.getManguera().getId().equals(mangueraId))
                .map(LecturaResponse::de)
                .toList();
    }

    @Transactional
    public LecturaResponse abrir(AperturaRequest solicitud, Integer usuarioId) {
        if (solicitud.fecha().isAfter(LocalDate.now(Fechas.ZONA))) {
            throw new ReglaDeNegocioException("No se pueden registrar lecturas de una fecha futura");
        }
        Manguera manguera = mangueras.findById(solicitud.mangueraId())
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la manguera " + solicitud.mangueraId()));
        if (!manguera.estaActiva()) {
            throw new ReglaDeNegocioException("La manguera " + manguera.getNumero() + " del surtidor "
                    + manguera.getSurtidor().getCodigo() + " está inactiva");
        }
        Turno turno = turnos.findById(solicitud.turnoId())
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el turno " + solicitud.turnoId()));
        if (lecturas.existsByMangueraIdAndFechaAndTurnoId(manguera.getId(), solicitud.fecha(), turno.getId())) {
            throw new DatoDuplicadoException("Ya se registró la lectura de la manguera " + manguera.getNumero()
                    + " del surtidor " + manguera.getSurtidor().getCodigo() + " para el turno "
                    + turno.getNombre() + " del " + solicitud.fecha());
        }
        LecturaContometro lectura = lecturas.save(new LecturaContometro(manguera, solicitud.fecha(), turno,
                solicitud.lecturaInicial(), usuarioId));
        return LecturaResponse.de(lectura);
    }

    @Transactional
    public LecturaResponse cerrar(Integer id, BigDecimal lecturaFinal) {
        LecturaContometro lectura = lecturas.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la lectura " + id));
        if (lectura.estaCerrada()) {
            throw new ReglaDeNegocioException("La lectura ya fue cerrada con " + texto(lectura.getLecturaFinal()));
        }
        if (lecturaFinal.compareTo(lectura.getLecturaInicial()) < 0) {
            throw new ReglaDeNegocioException("La lectura final (" + texto(lecturaFinal)
                    + ") no puede ser menor que la inicial (" + texto(lectura.getLecturaInicial()) + ")");
        }
        lectura.cerrar(lecturaFinal);
        return LecturaResponse.de(lectura);
    }

    /** 1000.000 y 1000 se muestran igual en los mensajes: 1000. */
    private static String texto(BigDecimal numero) {
        return numero.stripTrailingZeros().toPlainString();
    }
}
