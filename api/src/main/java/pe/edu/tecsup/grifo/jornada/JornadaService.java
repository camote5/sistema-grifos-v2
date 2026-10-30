package pe.edu.tecsup.grifo.jornada;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.jornada.CalculoDeJornada.Minutos;
import pe.edu.tecsup.grifo.jornada.CalculoDeJornada.Tramo;
import pe.edu.tecsup.grifo.jornada.dto.JornadaDtos.CorreccionRequest;
import pe.edu.tecsup.grifo.jornada.dto.JornadaDtos.JornadaResponse;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.terminal.SesionTerminalRepository;
import pe.edu.tecsup.grifo.trabajador.TrabajadorRepository;
import pe.edu.tecsup.grifo.turno.Turno;
import pe.edu.tecsup.grifo.turno.TurnoRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Ciclo de la jornada (docs/v2/backend.md 4.14): se abre al iniciar sesión un operador, suma sus
 * sesiones, se cierra con «Cerrar turno», se cierra sola si se olvidó y el administrador la corrige
 * con motivo. Solo las cuentas OPERADOR con trabajador controlan horas.
 */
@Service
public class JornadaService {

    /** Se puede abrir la jornada de un turno programado hasta 2 horas antes de su inicio. */
    static final Duration ANTICIPACION = Duration.ofHours(2);
    /** Una jornada abierta sin sesiones vigentes se cierra sola 2 horas después del fin programado. */
    static final Duration ESPERA_DE_CIERRE = Duration.ofHours(2);

    private final JornadaRepository jornadas;
    private final ProgramacionTurnoRepository programaciones;
    private final SesionTerminalRepository sesiones;
    private final TurnoRepository turnos;
    private final TrabajadorRepository trabajadores;
    private final UsuarioRepository usuarios;
    private final Duration duracionToken;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaccion;

    public JornadaService(JornadaRepository jornadas, ProgramacionTurnoRepository programaciones,
            SesionTerminalRepository sesiones, TurnoRepository turnos, TrabajadorRepository trabajadores,
            UsuarioRepository usuarios, @Value("${grifo.jwt.duracion}") Duration duracionToken, JdbcTemplate jdbc,
            PlatformTransactionManager transacciones) {
        this.jdbc = jdbc;
        this.transaccion = new TransactionTemplate(transacciones);
        this.jornadas = jornadas;
        this.programaciones = programaciones;
        this.sesiones = sesiones;
        this.turnos = turnos;
        this.trabajadores = trabajadores;
        this.usuarios = usuarios;
        this.duracionToken = duracionToken;
    }

    /**
     * La sesión recién abierta se suma a la jornada abierta del trabajador o abre una nueva: con el
     * turno programado cuya ventana contiene la hora, o no programada con el turno de la hora.
     */
    @Transactional
    public void alAbrirSesion(SesionTerminal sesion) {
        Usuario usuario = sesion.getUsuario();
        Integer trabajador = usuario.getTrabajadorId();
        if (trabajador == null || !"OPERADOR".equals(usuario.getRol().getCodigo())) {
            return;
        }
        OffsetDateTime ahora = sesion.getInicio();
        Optional<Jornada> abierta = jornadas.abiertaDe(trabajador);
        if (abierta.isPresent() && olvidada(abierta.get(), ahora)) {
            cerrarSola(abierta.get(), ahora);
            jornadas.saveAndFlush(abierta.get());
            abierta = Optional.empty();
        }
        Jornada jornada = abierta.orElseGet(() -> jornadas.saveAndFlush(nueva(trabajador, ahora)));
        sesion.asignarJornada(jornada.getId());
    }

    /** Un ingreso rechazado no cuenta: sale de la jornada y, si era la única sesión, la jornada se descarta. */
    @Transactional
    public void alRechazarSesion(SesionTerminal sesion) {
        Integer id = sesion.getJornadaId();
        if (id == null) {
            return;
        }
        sesion.asignarJornada(null);
        sesiones.flush();
        if (sesiones.deJornada(id).isEmpty()) {
            jornadas.deleteById(id);
        }
    }

    /** La jornada abierta del operador, con los minutos hasta ahora (para el contador de la terminal). */
    @Transactional(readOnly = true)
    public JornadaResponse actual(Sesion sesion) {
        Jornada jornada = jornadas.abiertaParaLeer(trabajadorDe(sesion))
                .orElseThrow(() -> new RecursoNoEncontradoException("No tienes una jornada abierta"));
        OffsetDateTime ahora = Fechas.ahora();
        List<Tramo> tramos = tramos(jornada, ahora);
        jornada.aplicar(calcular(jornada, tramos, ahora));
        return JornadaResponse.de(jornada, segundos(tramos), ahora);
    }

    /** «Cerrar turno»: cierra la sesión de la terminal y la jornada; para volver a trabajar se abre otra. */
    @Transactional
    public JornadaResponse cerrarActual(Sesion sesion) {
        Jornada jornada = jornadas.abiertaDe(trabajadorDe(sesion))
                .orElseThrow(() -> new RecursoNoEncontradoException("No tienes una jornada abierta"));
        OffsetDateTime ahora = Fechas.ahora();
        if (sesion.sesionId() != null) {
            sesiones.findById(sesion.sesionId()).filter(SesionTerminal::estaAbierta)
                    .ifPresent(s -> s.cerrar(ahora, SesionTerminal.SALIDA));
        }
        List<Tramo> tramos = tramos(jornada, ahora);
        jornada.aplicar(calcular(jornada, tramos));
        jornada.cerrar(ahora, Jornada.TRABAJADOR, sesion.usuarioId());
        return JornadaResponse.de(jornada, segundos(tramos), ahora);
    }

    /**
     * Cierra las jornadas olvidadas: sin sesiones vigentes y pasadas 2 horas del fin programado (o de
     * la última sesión, si no era programada). La salida es el fin de la última sesión. Cada jornada
     * va en su propia transacción y en el mismo orden que un ingreso (cuenta, sesión, jornada); si la
     * cuenta está entrando en ese momento, se salta: ese ingreso ya revisa si la jornada se olvidó.
     */
    public int cerrarOlvidadas(OffsetDateTime ahora) {
        int cerradas = 0;
        for (Integer id : jdbc.queryForList("SELECT id FROM asistencia WHERE estado = 'ABIERTA' ORDER BY id",
                Integer.class)) {
            Boolean cerrada = transaccion.execute(t -> cerrarSiSeOlvido(id, ahora));
            if (Boolean.TRUE.equals(cerrada)) {
                cerradas++;
            }
        }
        return cerradas;
    }

    private boolean cerrarSiSeOlvido(Integer id, OffsetDateTime ahora) {
        Integer trabajador = jdbc.queryForList("SELECT trabajador_id FROM asistencia WHERE id = ?", Integer.class, id)
                .stream().findFirst().orElse(null);
        if (trabajador == null) {
            return false;
        }
        // La cuenta del trabajador: si otro la tiene bloqueada (está entrando), no se espera.
        boolean tieneCuenta = jdbc.queryForObject("SELECT count(*) FROM usuario WHERE trabajador_id = ?",
                Integer.class, trabajador) > 0;
        boolean libre = !jdbc.queryForList("SELECT id FROM usuario WHERE trabajador_id = ? FOR UPDATE SKIP LOCKED",
                Integer.class, trabajador).isEmpty();
        if (tieneCuenta && !libre) {
            return false;
        }
        Optional<Jornada> abierta = jornadas.abiertaDe(trabajador);
        if (abierta.isEmpty() || !abierta.get().getId().equals(id) || !olvidada(abierta.get(), ahora)) {
            return false;
        }
        cerrarSola(abierta.get(), ahora);
        return true;
    }

    /**
     * El administrador corrige la entrada y la salida con un motivo. Las sesiones se recortan a ese
     * rango y la primera y la última se estiran hasta él; los minutos se recalculan.
     */
    @Transactional
    public JornadaResponse corregir(Integer id, CorreccionRequest cambios, Sesion administrador) {
        Jornada jornada = jornadas.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la jornada " + id));
        if (!cambios.salida().isAfter(cambios.entrada())) {
            throw new ReglaDeNegocioException("La salida debe ser posterior a la entrada");
        }
        OffsetDateTime ahora = Fechas.ahora();
        if (cambios.salida().isAfter(ahora)) {
            throw new ReglaDeNegocioException("La salida no puede ser posterior a la hora actual");
        }
        List<SesionTerminal> propias = sesiones.deJornada(id);
        if (propias.stream().anyMatch(s -> vigente(s, ahora))) {
            throw new ReglaDeNegocioException("El trabajador tiene una sesión abierta en esta jornada; "
                    + "sácalo de la terminal antes de corregirla");
        }
        propias.stream().filter(SesionTerminal::estaAbierta)
                .forEach(s -> s.cerrar(vencimiento(s), SesionTerminal.VENCIDA));
        List<Tramo> tramos = recortar(tramos(jornada, ahora), cambios.entrada(), cambios.salida());
        jornada.corregir(cambios.entrada(), cambios.salida(), administrador.usuarioId(), cambios.motivo().trim());
        jornada.aplicar(calcular(jornada, tramos));
        return JornadaResponse.de(jornada, segundos(tramos), ahora);
    }

    /**
     * Los minutos de una jornada abierta hasta ahora, para los resúmenes en vivo. Se aplican a la
     * entidad solo para leerlos: quien llama está en una transacción de solo lectura y no se guardan.
     */
    long enVivo(Jornada jornada, OffsetDateTime ahora) {
        List<Tramo> tramos = tramos(jornada, ahora);
        jornada.aplicar(calcular(jornada, tramos, ahora));
        return segundos(tramos);
    }

    // ---------- apoyo ----------

    private Jornada nueva(Integer trabajador, OffsetDateTime ahora) {
        LocalDate hoy = ahora.atZoneSameInstant(Fechas.ZONA).toLocalDate();
        // Hoy y ayer: un turno Noche de ayer sigue hasta las 06:00 de hoy. Si caben dos (Noche de ayer
        // no trabajada y Mañana de hoy), gana el de inicio más cercano a la entrada.
        Jornada elegida = null;
        long distancia = Long.MAX_VALUE;
        for (LocalDate fecha : List.of(hoy.minusDays(1), hoy)) {
            Optional<ProgramacionTurno> programada = programaciones.findByTrabajadorIdAndFecha(trabajador, fecha);
            if (programada.isEmpty()) {
                continue;
            }
            Turno turno = programada.get().getTurno();
            OffsetDateTime inicio = inicioDe(fecha, turno);
            OffsetDateTime fin = finDe(fecha, turno);
            boolean enVentana = !ahora.isBefore(inicio.minus(ANTICIPACION)) && ahora.isBefore(fin);
            long lejos = Math.abs(Duration.between(inicio, ahora).toSeconds());
            if (enVentana && lejos < distancia && !jornadas.existsByTrabajadorIdAndProgramadoInicio(trabajador, inicio)) {
                elegida = new Jornada(trabajadores.getReferenceById(trabajador), fecha, turno, inicio, fin, ahora);
                distancia = lejos;
            }
        }
        if (elegida != null) {
            return elegida;
        }
        LocalTime hora = ahora.atZoneSameInstant(Fechas.ZONA).toLocalTime();
        Turno turno = turnos.findAll().stream().filter(t -> t.incluye(hora)).findFirst()
                .orElseThrow(() -> new ReglaDeNegocioException("No hay un turno que cubra las " + hora));
        boolean deAyer = turno.getHoraFin().isBefore(turno.getHoraInicio()) && hora.isBefore(turno.getHoraFin());
        return new Jornada(trabajadores.getReferenceById(trabajador), deAyer ? hoy.minusDays(1) : hoy, turno, null, null,
                ahora);
    }

    static OffsetDateTime inicioDe(LocalDate fecha, Turno turno) {
        return fecha.atTime(turno.getHoraInicio()).atZone(Fechas.ZONA).toOffsetDateTime();
    }

    /** El turno Noche termina al día siguiente. */
    static OffsetDateTime finDe(LocalDate fecha, Turno turno) {
        LocalDate dia = turno.getHoraFin().isAfter(turno.getHoraInicio()) ? fecha : fecha.plusDays(1);
        return dia.atTime(turno.getHoraFin()).atZone(Fechas.ZONA).toOffsetDateTime();
    }

    private boolean olvidada(Jornada jornada, OffsetDateTime ahora) {
        List<SesionTerminal> propias = sesiones.deJornada(jornada.getId());
        if (propias.stream().anyMatch(s -> vigente(s, ahora))) {
            return false;
        }
        // Una no programada espera al menos el fin del turno de su hora: una pausa larga no la parte.
        OffsetDateTime referencia = jornada.isProgramada() ? jornada.getProgramadoFin()
                : mayor(finDe(jornada.getFecha(), jornada.getTurno()), ultimaSalida(propias, jornada));
        return !ahora.isBefore(referencia.plus(ESPERA_DE_CIERRE));
    }

    private void cerrarSola(Jornada jornada, OffsetDateTime ahora) {
        List<SesionTerminal> propias = sesiones.deJornada(jornada.getId());
        propias.stream().filter(SesionTerminal::estaAbierta)
                .forEach(s -> s.cerrar(vencimiento(s), SesionTerminal.VENCIDA));
        List<Tramo> tramos = tramos(jornada, ahora);
        jornada.aplicar(calcular(jornada, tramos));
        jornada.cerrar(ultimaSalida(propias, jornada), Jornada.SIN_CIERRE, null);
    }

    private OffsetDateTime ultimaSalida(List<SesionTerminal> propias, Jornada jornada) {
        return propias.stream().map(s -> s.estaAbierta() ? vencimiento(s) : s.getFin())
                .max(Comparator.naturalOrder()).orElse(jornada.getEntrada());
    }

    /** Las sesiones de la jornada como tramos: una abierta cuenta hasta ahora o hasta que venció su token. */
    private List<Tramo> tramos(Jornada jornada, OffsetDateTime ahora) {
        List<Tramo> tramos = new ArrayList<>();
        for (SesionTerminal s : sesiones.deJornada(jornada.getId())) {
            if (!s.estaAbierta() && s.estaPendiente()) {
                continue;  // un ingreso que terminó sin que el administrador lo aprobara no cuenta
            }
            OffsetDateTime fin = s.estaAbierta() ? menor(ahora, vencimiento(s)) : s.getFin();
            if (fin.isAfter(s.getInicio())) {
                tramos.add(new Tramo(s.getInicio(), fin));
            }
        }
        return tramos;
    }

    private static List<Tramo> recortar(List<Tramo> tramos, OffsetDateTime entrada, OffsetDateTime salida) {
        List<Tramo> dentro = new ArrayList<>();
        for (Tramo t : tramos) {
            OffsetDateTime inicio = t.inicio().isBefore(entrada) ? entrada : t.inicio();
            OffsetDateTime fin = menor(t.fin(), salida);
            if (fin.isAfter(inicio)) {
                dentro.add(new Tramo(inicio, fin));
            }
        }
        if (dentro.isEmpty()) {
            return List.of(new Tramo(entrada, salida));
        }
        dentro.sort(Comparator.comparing(Tramo::inicio));
        dentro.set(0, new Tramo(entrada, dentro.get(0).fin()));
        int ultimo = dentro.size() - 1;
        dentro.set(ultimo, new Tramo(dentro.get(ultimo).inicio(), salida));
        return dentro;
    }

    private static Minutos calcular(Jornada jornada, List<Tramo> tramos) {
        return CalculoDeJornada.calcular(jornada.getProgramadoInicio(), jornada.getProgramadoFin(), tramos);
    }

    /** En curso: la falta llega solo hasta ahora. */
    private static Minutos calcular(Jornada jornada, List<Tramo> tramos, OffsetDateTime ahora) {
        return CalculoDeJornada.calcular(jornada.getProgramadoInicio(), jornada.getProgramadoFin(), tramos, ahora);
    }

    private static long segundos(List<Tramo> tramos) {
        return tramos.stream().mapToLong(t -> Duration.between(t.inicio(), t.fin()).toSeconds()).sum();
    }

    private OffsetDateTime vencimiento(SesionTerminal s) {
        return s.vencimiento(duracionToken);
    }

    private boolean vigente(SesionTerminal s, OffsetDateTime ahora) {
        return s.estaAbierta() && vencimiento(s).isAfter(ahora);
    }

    private static OffsetDateTime menor(OffsetDateTime a, OffsetDateTime b) {
        return a.isBefore(b) ? a : b;
    }

    private static OffsetDateTime mayor(OffsetDateTime a, OffsetDateTime b) {
        return a.isAfter(b) ? a : b;
    }

    private Integer trabajadorDe(Sesion sesion) {
        return usuarios.findById(sesion.usuarioId()).map(Usuario::getTrabajadorId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No tienes una jornada abierta"));
    }
}
