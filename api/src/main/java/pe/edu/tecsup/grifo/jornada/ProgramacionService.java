package pe.edu.tecsup.grifo.jornada;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.correccion.HistorialConfiguracion;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.DiaProgramado;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ProgramacionDeTrabajador;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ProgramacionRequest;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.TurnoResponse;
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
    private final HistorialConfiguracion historial;

    public ProgramacionService(ProgramacionTurnoRepository programaciones, JornadaRepository jornadas,
            TurnoRepository turnos, TrabajadorRepository trabajadores, UsuarioRepository usuarios,
            HistorialConfiguracion historial) {
        this.historial = historial;
        this.programaciones = programaciones;
        this.jornadas = jornadas;
        this.turnos = turnos;
        this.trabajadores = trabajadores;
        this.usuarios = usuarios;
    }

    /** Los turnos que se pueden asignar, por hora de inicio del día (Mañana, Tarde, Noche). */
    @Transactional(readOnly = true)
    public List<TurnoResponse> turnos() {
        return turnos.findAll().stream().sorted(java.util.Comparator.comparing(Turno::getHoraInicio))
                .map(t -> new TurnoResponse(t.getId(), t.getNombre(), t.getHoraInicio(), t.getHoraFin())).toList();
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

    /**
     * Asigna el turno de un día; turnoId en null lo deja de descanso. Un día pasado sin jornada se
     * cambia solo con motivo y queda en el historial de cambios (quién, cuándo, antes y después).
     */
    @Transactional
    public void asignar(ProgramacionRequest cambio, Sesion administrador) {
        Usuario persona = usuarios.personalConHorario().stream()
                .filter(u -> u.getTrabajadorId().equals(cambio.trabajadorId())).findFirst()
                .orElseThrow(() -> new RecursoNoEncontradoException("El trabajador " + cambio.trabajadorId()
                        + " no tiene una cuenta de operador activa"));
        if (jornadas.existsByTrabajadorIdAndFecha(cambio.trabajadorId(), cambio.fecha())) {
            throw new ReglaDeNegocioException("El " + cambio.fecha() + " ya se trabajó: su programación no se cambia");
        }
        boolean pasado = cambio.fecha().isBefore(LocalDate.now(Fechas.ZONA));
        String motivo = cambio.motivo() == null ? "" : cambio.motivo().trim();
        if (pasado && motivo.length() < 5) {
            throw new ReglaDeNegocioException("Para cambiar la programación de un día pasado (" + cambio.fecha()
                    + ") escribe el motivo, por ejemplo un descanso médico");
        }
        Turno nuevo = cambio.turnoId() == null ? null : turno(cambio.turnoId());
        String antes = programaciones.findByTrabajadorIdAndFecha(cambio.trabajadorId(), cambio.fecha())
                .map(p -> p.getTurno().getNombre()).orElse("Descanso");
        aplicar(cambio.trabajadorId(), cambio.fecha(), nuevo, administrador.usuarioId());
        if (pasado) {
            String despues = nuevo == null ? "Descanso" : nuevo.getNombre();
            Map<String, Object> de = new LinkedHashMap<>(Map.of("fecha", cambio.fecha().toString(), "turno", antes));
            Map<String, Object> a = new LinkedHashMap<>(Map.of("fecha", cambio.fecha().toString(), "turno", despues));
            historial.registrar(administrador.usuarioId(), HistorialConfiguracion.PROGRAMA, cambio.trabajadorId(),
                    HistorialConfiguracion.MODIFICAR, "Programación de " + persona.nombreVisible() + " del "
                            + cambio.fecha() + ": " + antes + " → " + despues + ". Motivo: " + motivo, de, a);
        }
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
