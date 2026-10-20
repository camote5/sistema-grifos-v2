package pe.edu.tecsup.grifo.lectura;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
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
 * El contómetro de una manguera solo avanza, así que sus lecturas deben ser coherentes en el
 * tiempo (GRIFO-33): la inicial de un turno no baja de la final del turno anterior, y ninguna
 * lectura supera la inicial del turno siguiente si ese ya se registró.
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
        validarCoherencia(manguera.getId(), solicitud.fecha(), turno.getId(), "inicial", solicitud.lecturaInicial());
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
        validarCoherencia(lectura.getManguera().getId(), lectura.getFecha(), lectura.getTurno().getId(), "final",
                lecturaFinal);
        lectura.cerrar(lecturaFinal);
        return LecturaResponse.de(lectura);
    }

    /**
     * GRIFO-33. Una lectura nueva no puede ser menor que la última del turno anterior (su final, o
     * su inicial si sigue abierto) ni mayor que la inicial del turno siguiente.
     */
    private void validarCoherencia(Integer mangueraId, LocalDate fecha, Short turnoId, String tipo,
            BigDecimal valor) {
        Optional<LecturaContometro> anterior =
                lecturas.buscarAnteriores(mangueraId, fecha, turnoId, Limit.of(1)).stream().findFirst();
        if (anterior.isPresent()) {
            LecturaContometro previa = anterior.get();
            BigDecimal referencia = previa.estaCerrada() ? previa.getLecturaFinal() : previa.getLecturaInicial();
            if (valor.compareTo(referencia) < 0) {
                throw new ReglaDeNegocioException("La lectura " + tipo + " (" + texto(valor)
                        + ") no puede ser menor que la lectura " + (previa.estaCerrada() ? "final" : "inicial")
                        + " del turno anterior (" + texto(referencia) + ", " + turnoYFecha(previa) + ")");
            }
        }
        Optional<LecturaContometro> siguiente =
                lecturas.buscarSiguientes(mangueraId, fecha, turnoId, Limit.of(1)).stream().findFirst();
        if (siguiente.isPresent() && valor.compareTo(siguiente.get().getLecturaInicial()) > 0) {
            throw new ReglaDeNegocioException("La lectura " + tipo + " (" + texto(valor)
                    + ") no puede ser mayor que la lectura inicial del turno siguiente ("
                    + texto(siguiente.get().getLecturaInicial()) + ", " + turnoYFecha(siguiente.get()) + ")");
        }
    }

    private static String turnoYFecha(LecturaContometro lectura) {
        return "turno " + lectura.getTurno().getNombre() + " del " + lectura.getFecha();
    }

    /** 1000.000 y 1000 se muestran igual en los mensajes: 1000. */
    private static String texto(BigDecimal numero) {
        return numero.stripTrailingZeros().toPlainString();
    }
}
