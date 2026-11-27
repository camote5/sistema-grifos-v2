package pe.edu.tecsup.grifo.jornada;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.jornada.dto.JornadaDtos.JornadaResponse;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.Anomalia;
import pe.edu.tecsup.grifo.jornada.dto.PersonalDtos.ResumenDeTrabajador;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Resumen por período y anomalías del personal (4.14). Un día programado sin jornada es falta
 * (todos sus minutos) cuando su turno ya terminó; los minutos programados cuentan los turnos ya
 * terminados, para comparar con lo trabajado.
 */
@Service
public class ResumenDePersonal {

    public static final String DESTACADO = "DESTACADO";
    public static final String CON_OBSERVACIONES = "CON_OBSERVACIONES";
    public static final String EN_RIESGO = "EN_RIESGO";

    static final Duration JORNADA_LARGA = Duration.ofHours(16);
    static final Duration DESCANSO_MINIMO = Duration.ofHours(8);

    private final JornadaRepository jornadas;
    private final ProgramacionTurnoRepository programaciones;
    private final UsuarioRepository usuarios;
    private final JdbcTemplate jdbc;
    private final JornadaService ciclo;

    public ResumenDePersonal(JornadaRepository jornadas, ProgramacionTurnoRepository programaciones,
            UsuarioRepository usuarios, JdbcTemplate jdbc, JornadaService ciclo) {
        this.ciclo = ciclo;
        this.jornadas = jornadas;
        this.programaciones = programaciones;
        this.usuarios = usuarios;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<ResumenDeTrabajador> resumen(LocalDate desde, LocalDate hasta) {
        Periodo periodo = Periodo.de(desde, hasta);
        OffsetDateTime ahora = Fechas.ahora();
        Map<Integer, List<Jornada>> porTrabajador = agrupar(enVivo(jornadas.entre(periodo.desde(), periodo.hasta()), ahora));
        Map<Integer, List<ProgramacionTurno>> programadas = new HashMap<>();
        for (ProgramacionTurno p : programaciones.entre(periodo.desde(), periodo.hasta())) {
            programadas.computeIfAbsent(p.getTrabajador().getId(), k -> new ArrayList<>()).add(p);
        }
        List<ResumenDeTrabajador> filas = new ArrayList<>();
        for (Usuario u : usuarios.personalConHorario()) {
            Integer id = u.getTrabajadorId();
            filas.add(fila(id, u.nombreVisible(), u.getTrabajador().getDni(), u.getUsername(),
                    porTrabajador.getOrDefault(id, List.of()), programadas.getOrDefault(id, List.of()), ahora));
        }
        return filas;
    }

    /**
     * El resumen de un trabajador en cualquier rango, sin el límite de 93 días del resumen por período: lo usa el
     * historial laboral (4.24), que va desde su ingreso. Mismas reglas que el resumen.
     */
    @Transactional(readOnly = true)
    public ResumenDeTrabajador resumenDe(Integer trabajadorId, String nombre, String dni, String usuario, LocalDate desde,
            LocalDate hasta) {
        OffsetDateTime ahora = Fechas.ahora();
        if (hasta.isBefore(desde)) {
            return fila(trabajadorId, nombre, dni, usuario, List.of(), List.of(), ahora);
        }
        return fila(trabajadorId, nombre, dni, usuario, enVivo(jornadas.deTrabajador(trabajadorId, desde, hasta), ahora),
                programaciones.deTrabajador(trabajadorId, desde, hasta), ahora);
    }

    private ResumenDeTrabajador fila(Integer id, String nombre, String dni, String usuario, List<Jornada> propias,
            List<ProgramacionTurno> dias, OffsetDateTime ahora) {
        int diasFaltados = 0;
        int minutosProgramados = 0;
        int minutosDeFaltas = 0;
        for (ProgramacionTurno p : dias) {
            OffsetDateTime fin = JornadaService.finDe(p.getFecha(), p.getTurno());
            OffsetDateTime inicio = JornadaService.inicioDe(p.getFecha(), p.getTurno());
            if (fin.isAfter(ahora)) {
                // En curso: cuenta lo programado hasta ahora (como la falta en vivo); aún no es falta.
                if (inicio.isBefore(ahora)) {
                    minutosProgramados += (int) Duration.between(inicio, ahora).toMinutes();
                }
                continue;
            }
            int minutos = (int) Duration.between(inicio, fin).toMinutes();
            minutosProgramados += minutos;
            if (propias.stream().noneMatch(j -> cubre(j, inicio, fin, ahora))) {
                diasFaltados++;
                minutosDeFaltas += minutos;
            }
        }
        int diasTrabajados = (int) propias.stream().map(Jornada::getFecha).distinct().count();
        int trabajados = propias.stream().mapToInt(Jornada::getMinutosTrabajados).sum();
        int tardanzas = (int) propias.stream().filter(j -> j.getMinutosTardanza() > 0).count();
        return new ResumenDeTrabajador(id, nombre, dni, usuario, dias.size(), diasTrabajados, diasFaltados,
                minutosProgramados, trabajados, propias.stream().mapToInt(Jornada::getMinutosExtra).sum(),
                propias.stream().mapToInt(Jornada::getMinutosFalta).sum() + minutosDeFaltas,
                propias.stream().mapToInt(Jornada::getMinutosTardanza).sum(), tardanzas,
                diasTrabajados == 0 ? 0 : trabajados / diasTrabajados,
                calificar(diasFaltados, tardanzas, trabajados, minutosProgramados));
    }

    /**
     * Si la jornada corresponde a ese turno programado: la del turno, o una no programada que se cruza
     * con su horario. Otra jornada del mismo día fuera del turno no oculta la falta.
     */
    private static boolean cubre(Jornada j, OffsetDateTime inicio, OffsetDateTime fin, OffsetDateTime ahora) {
        if (j.isProgramada()) {
            return inicio.isEqual(j.getProgramadoInicio());
        }
        OffsetDateTime salida = j.getSalida() != null ? j.getSalida() : ahora;
        return j.getEntrada().isBefore(fin) && salida.isAfter(inicio);
    }

    /** La suma de resúmenes de rangos que no se cruzan (los contratos de un trabajador), con su calificación. */
    public static ResumenDeTrabajador sumar(Integer id, String nombre, String dni, String usuario,
            List<ResumenDeTrabajador> partes) {
        int programados = 0, trabajados = 0, faltados = 0, minProgramados = 0, minTrabajados = 0, extra = 0, falta = 0,
                minTardanza = 0, tardanzas = 0;
        for (ResumenDeTrabajador r : partes) {
            programados += r.diasProgramados();
            trabajados += r.diasTrabajados();
            faltados += r.diasFaltados();
            minProgramados += r.minutosProgramados();
            minTrabajados += r.minutosTrabajados();
            extra += r.minutosExtra();
            falta += r.minutosFalta();
            minTardanza += r.minutosTardanza();
            tardanzas += r.tardanzas();
        }
        return new ResumenDeTrabajador(id, nombre, dni, usuario, programados, trabajados, faltados, minProgramados,
                minTrabajados, extra, falta, minTardanza, tardanzas, trabajados == 0 ? 0 : minTrabajados / trabajados,
                calificar(faltados, tardanzas, minTrabajados, minProgramados));
    }

    static String calificar(int faltas, int tardanzas, int trabajados, int programados) {
        if (faltas == 0 && tardanzas == 0 && trabajados >= programados) {
            return DESTACADO;
        }
        return faltas <= 1 && tardanzas <= 2 ? CON_OBSERVACIONES : EN_RIESGO;
    }

    /** Las jornadas de un trabajador en el período, de la más antigua a la más reciente. */
    @Transactional(readOnly = true)
    public List<JornadaResponse> jornadasDe(Integer trabajadorId, LocalDate desde, LocalDate hasta) {
        Periodo periodo = Periodo.de(desde, hasta);
        OffsetDateTime ahora = Fechas.ahora();
        return jornadas.deTrabajador(trabajadorId, periodo.desde(), periodo.hasta()).stream()
                .map(j -> JornadaResponse.de(j, j.estaAbierta() ? ciclo.enVivo(j, ahora) : j.getMinutosTrabajados() * 60L,
                        ahora))
                .toList();
    }

    /**
     * Anomalías del período: jornadas cerradas solas, de más de 16 h, con menos de 8 h de descanso
     * desde la anterior, no programadas, e ingresos rechazados por sesión doble.
     */
    @Transactional(readOnly = true)
    public List<Anomalia> anomalias(LocalDate desde, LocalDate hasta) {
        Periodo periodo = Periodo.de(desde, hasta);
        OffsetDateTime ahora = Fechas.ahora();
        Map<Integer, String> nombres = new HashMap<>();
        for (Usuario u : usuarios.personalConHorario()) {
            nombres.put(u.getTrabajadorId(), u.nombreVisible());
        }
        List<Anomalia> anomalias = new ArrayList<>();
        // Desde el día anterior: el descanso de la primera jornada se mide contra la última de antes.
        for (Map.Entry<Integer, List<Jornada>> grupo
                : agrupar(jornadas.entre(periodo.desde().minusDays(1), periodo.hasta())).entrySet()) {
            Integer id = grupo.getKey();
            String nombre = nombres.getOrDefault(id, grupo.getValue().get(0).getTrabajador().nombreCompleto());
            Jornada previa = null;
            for (Jornada j : grupo.getValue()) {
                if (j.getFecha().isBefore(periodo.desde())) {
                    previa = j;
                    continue;
                }
                OffsetDateTime salida = j.getSalida() != null ? j.getSalida() : ahora;
                if (Jornada.SIN_CIERRE.equals(j.getCierre())) {
                    anomalias.add(new Anomalia("SIN_CIERRE", id, nombre, j.getFecha(),
                            "La jornada se cerró sola: no se usó «Cerrar turno»"));
                }
                Duration largo = Duration.between(j.getEntrada(), salida);
                if (largo.compareTo(JORNADA_LARGA) > 0) {
                    anomalias.add(new Anomalia("JORNADA_LARGA", id, nombre, j.getFecha(),
                            "Jornada de " + horas(largo) + " (más de 16 h)"));
                }
                if (previa != null && previa.getSalida() != null) {
                    Duration descanso = Duration.between(previa.getSalida(), j.getEntrada());
                    if (descanso.compareTo(DESCANSO_MINIMO) < 0) {
                        anomalias.add(new Anomalia("DESCANSO_CORTO", id, nombre, j.getFecha(),
                                "Descansó " + horas(descanso) + " desde la jornada anterior (menos de 8 h)"));
                    }
                }
                if (!j.isProgramada()) {
                    anomalias.add(new Anomalia("NO_PROGRAMADA", id, nombre, j.getFecha(),
                            "Trabajó sin turno programado (" + j.getTurno().getNombre() + ")"));
                }
                previa = j;
            }
        }
        OffsetDateTime inicio = periodo.desde().atStartOfDay(Fechas.ZONA).toOffsetDateTime();
        OffsetDateTime fin = periodo.hasta().plusDays(1).atStartOfDay(Fechas.ZONA).toOffsetDateTime();
        jdbc.query("""
                SELECT r.fecha_hora, r.motivo, u.username, u.trabajador_id, t.nombres, t.apellidos
                FROM ingreso_rechazado r JOIN usuario u ON u.id = r.usuario_id
                LEFT JOIN trabajador t ON t.id = u.trabajador_id
                WHERE r.fecha_hora >= ? AND r.fecha_hora < ? ORDER BY r.fecha_hora""", fila -> {
            Integer trabajador = (Integer) fila.getObject("trabajador_id");
            String nombre = trabajador == null ? fila.getString("username")
                    : fila.getString("nombres") + " " + fila.getString("apellidos");
            OffsetDateTime cuando = Fechas.enPeru(fila.getObject("fecha_hora", OffsetDateTime.class));
            anomalias.add(new Anomalia("SESION_DOBLE", trabajador, nombre, cuando.toLocalDate(),
                    "Ingreso rechazado a las " + cuando.toLocalTime().withNano(0) + ": " + fila.getString("motivo")));
        }, inicio, fin);
        anomalias.sort(Comparator.comparing(Anomalia::fecha).thenComparing(Anomalia::trabajador)
                .thenComparing(Anomalia::tipo));
        return anomalias;
    }

    /** Las jornadas abiertas guardan sus minutos al cerrarse: aquí se calculan hasta ahora. */
    private List<Jornada> enVivo(List<Jornada> lista, OffsetDateTime ahora) {
        lista.stream().filter(Jornada::estaAbierta).forEach(j -> ciclo.enVivo(j, ahora));
        return lista;
    }

    private static Map<Integer, List<Jornada>> agrupar(List<Jornada> lista) {
        Map<Integer, List<Jornada>> grupos = new HashMap<>();
        for (Jornada j : lista) {
            grupos.computeIfAbsent(j.getTrabajador().getId(), k -> new ArrayList<>()).add(j);
        }
        return grupos;
    }

    private static String horas(Duration d) {
        return d.toHours() + " h " + d.toMinutesPart() + " min";
    }
}
