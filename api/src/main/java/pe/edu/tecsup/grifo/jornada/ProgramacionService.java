package pe.edu.tecsup.grifo.jornada;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.DiaProgramado;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ProgramacionDeTrabajador;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ProgramacionRequest;
import pe.edu.tecsup.grifo.trabajador.TrabajadorRepository;
import pe.edu.tecsup.grifo.turno.Turno;
import pe.edu.tecsup.grifo.turno.TurnoRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Programación de turnos (4.14): el administrador asigna a cada trabajador Mañana, Tarde, Noche o
 * descanso, día por día, y copia una semana a la siguiente. Un día ya trabajado o pasado no se cambia.
 */
@Service
public class ProgramacionService {

    private final ProgramacionTurnoRepository programaciones;
    private final JornadaRepository jornadas;
    private final TurnoRepository turnos;
    private final TrabajadorRepository trabajadores;
    private final UsuarioRepository usuarios;

    public ProgramacionService(ProgramacionTurnoRepository programaciones, JornadaRepository jornadas,
            TurnoRepository turnos, TrabajadorRepository trabajadores, UsuarioRepository usuarios) {
        this.programaciones = programaciones;
        this.jornadas = jornadas;
        this.turnos = turnos;
        this.trabajadores = trabajadores;
        this.usuarios = usuarios;
    }

    /** La cuadrícula: cada trabajador con horario y, por día, su turno (o descanso) y si ya se trabajó. */
    @Transactional(readOnly = true)
    public List<ProgramacionDeTrabajador> listar(LocalDate desde, LocalDate hasta) {
        Periodo periodo = Periodo.de(desde, hasta);
        Map<String, ProgramacionTurno> porDia = new HashMap<>();
        for (ProgramacionTurno p : programaciones.entre(periodo.desde(), periodo.hasta())) {
            porDia.put(clave(p.getTrabajador().getId(), p.getFecha()), p);
        }
        Set<String> trabajadas = new HashSet<>();
        for (Jornada j : jornadas.entre(periodo.desde(), periodo.hasta())) {
            trabajadas.add(clave(j.getTrabajador().getId(), j.getFecha()));
        }
        List<ProgramacionDeTrabajador> filas = new ArrayList<>();
        for (Usuario u : usuarios.personalConHorario()) {
            Integer id = u.getTrabajadorId();
            List<DiaProgramado> dias = new ArrayList<>();
            for (LocalDate d = periodo.desde(); !d.isAfter(periodo.hasta()); d = d.plusDays(1)) {
                ProgramacionTurno p = porDia.get(clave(id, d));
                dias.add(new DiaProgramado(d, p == null ? null : p.getTurno().getId(),
                        p == null ? null : p.getTurno().getNombre(), trabajadas.contains(clave(id, d))));
            }
            filas.add(new ProgramacionDeTrabajador(id, u.nombreVisible(), dias));
        }
        return filas;
    }

    /** Asigna el turno de un día; turnoId en null lo deja de descanso. */
    @Transactional
    public void asignar(ProgramacionRequest cambio, Sesion administrador) {
        if (usuarios.personalConHorario().stream().noneMatch(u -> u.getTrabajadorId().equals(cambio.trabajadorId()))) {
            throw new RecursoNoEncontradoException("El trabajador " + cambio.trabajadorId()
                    + " no tiene una cuenta de operador activa");
        }
        editable(cambio.trabajadorId(), cambio.fecha());
        aplicar(cambio.trabajadorId(), cambio.fecha(), cambio.turnoId() == null ? null : turno(cambio.turnoId()),
                administrador.usuarioId());
    }

    /**
     * Copia la semana anterior a la que empieza el lunes indicado. Los días ya trabajados o pasados
     * se dejan como están. Devuelve la nueva semana.
     */
    @Transactional
    public List<ProgramacionDeTrabajador> copiarSemana(LocalDate lunes, Sesion administrador) {
        if (lunes.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new ReglaDeNegocioException("La semana se copia desde un lunes");
        }
        Map<String, Turno> anterior = new HashMap<>();
        for (ProgramacionTurno p : programaciones.entre(lunes.minusDays(7), lunes.minusDays(1))) {
            anterior.put(clave(p.getTrabajador().getId(), p.getFecha().plusDays(7)), p.getTurno());
        }
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        for (Usuario u : usuarios.personalConHorario()) {
            Integer id = u.getTrabajadorId();
            for (LocalDate d = lunes; d.isBefore(lunes.plusDays(7)); d = d.plusDays(1)) {
                if (!d.isBefore(hoy) && !jornadas.existsByTrabajadorIdAndFecha(id, d)) {
                    aplicar(id, d, anterior.get(clave(id, d)), administrador.usuarioId());
                }
            }
        }
        programaciones.flush();
        return listar(lunes, lunes.plusDays(6));
    }

    private void editable(Integer trabajador, LocalDate fecha) {
        if (fecha.isBefore(LocalDate.now(Fechas.ZONA))) {
            throw new ReglaDeNegocioException("No se cambia la programación de un día pasado (" + fecha + ")");
        }
        if (jornadas.existsByTrabajadorIdAndFecha(trabajador, fecha)) {
            throw new ReglaDeNegocioException("El " + fecha + " ya se trabajó: su programación no se cambia");
        }
    }

    private void aplicar(Integer trabajador, LocalDate fecha, Turno turno, Integer administrador) {
        var actual = programaciones.findByTrabajadorIdAndFecha(trabajador, fecha);
        if (turno == null) {
            actual.ifPresent(programaciones::delete);
        } else if (actual.isPresent()) {
            actual.get().cambiarTurno(turno, administrador);
        } else {
            programaciones.save(new ProgramacionTurno(trabajadores.getReferenceById(trabajador), fecha, turno,
                    administrador));
        }
    }

    private Turno turno(Short id) {
        return turnos.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe el turno " + id));
    }

    private static String clave(Integer trabajador, LocalDate fecha) {
        return trabajador + "|" + fecha;
    }
}
