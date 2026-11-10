package pe.edu.tecsup.grifo.terminal;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Secretos;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.ActivacionPendiente;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.CodigoDeActivacion;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.EquipoResponse;
import pe.edu.tecsup.grifo.terminal.dto.ActivacionDtos.SolicitudCreada;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.CredencialResponse;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalResponse;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Activar un equipo como terminal sin escribir la cuenta del administrador en la playa
 * (docs/v2/backend.md, 4.1):
 * 1. El equipo pide la activación con una referencia y guarda el secreto que recibe.
 * 2. El administrador aprueba desde su panel asignándole una terminal numerada y ve el código, que
 *    entrega al personal.
 * 3. El equipo escribe el código: con su secreto, recibe la credencial de la terminal.
 */
@Service
public class ActivacionDeEquipos {

    static final Duration VIGENCIA_SOLICITUD = Duration.ofMinutes(30);
    static final Duration VIGENCIA_CODIGO = Duration.ofMinutes(15);
    static final int INTENTOS = 5;
    /** El enlace de terminales es público: un tope evita que lo llenen de solicitudes falsas. */
    static final int MAXIMO_PENDIENTES = 20;

    private final SolicitudActivacionRepository solicitudes;
    private final TerminalRepository terminales;
    private final TerminalService terminalService;
    private final ApplicationEventPublisher eventos;
    private final UsuarioRepository usuarios;

    public ActivacionDeEquipos(SolicitudActivacionRepository solicitudes, TerminalRepository terminales,
            TerminalService terminalService, ApplicationEventPublisher eventos, UsuarioRepository usuarios) {
        this.solicitudes = solicitudes;
        this.terminales = terminales;
        this.terminalService = terminalService;
        this.eventos = eventos;
        this.usuarios = usuarios;
    }

    /** Público: el equipo pide activarse. */
    @Transactional
    public SolicitudCreada solicitar(String referencia) {
        OffsetDateTime ahora = Fechas.ahora();
        if (solicitudes.contarPendientes(ahora) >= MAXIMO_PENDIENTES) {
            throw new ReglaDeNegocioException("Hay demasiadas solicitudes pendientes; pide al administrador que las revise");
        }
        String secreto = Secretos.credencial();
        SolicitudActivacion solicitud = solicitudes.save(new SolicitudActivacion(referencia.trim(),
                Secretos.sha256(secreto), ahora, ahora.plus(VIGENCIA_SOLICITUD)));
        eventos.publishEvent(new EventosDeActivacion.Solicitada(ActivacionPendiente.de(solicitud)));
        return new SolicitudCreada(solicitud.getId(), secreto, Fechas.enPeru(solicitud.getVenceEn()));
    }

    @Transactional(readOnly = true)
    public List<ActivacionPendiente> pendientes() {
        return solicitudes.pendientes(Fechas.ahora()).stream().map(ActivacionPendiente::de).toList();
    }

    /**
     * El administrador asigna la terminal y recibe el código; es la única vez que se muestra. Si la
     * terminal tenía otra solicitud aprobada sin usar, esa deja de servir.
     */
    @Transactional
    public CodigoDeActivacion aprobar(Long id, Integer terminalId, Sesion administrador) {
        SolicitudActivacion solicitud = pendiente(id);
        Terminal terminal = terminales.paraActualizar(terminalId)
                .filter(t -> t.getNumero() != null && t.estaActiva() && t.getEstacion().estaActiva())
                .orElseThrow(() -> new ReglaDeNegocioException("Esa terminal no existe o está inactiva"));
        solicitudes.aprobadasDe(terminalId).forEach(SolicitudActivacion::anular);
        String codigo = Secretos.codigoDeActivacion();
        OffsetDateTime ahora = Fechas.ahora();
        solicitud.aprobar(terminal, Secretos.sha256(codigo), administrador.usuarioId(), ahora,
                ahora.plus(VIGENCIA_CODIGO));
        eventos.publishEvent(new EventosDeActivacion.Resuelta(id));
        return new CodigoDeActivacion(id, codigo, Fechas.enPeru(solicitud.getVenceEn()), terminal.getCodigo(),
                terminal.getNombre(), terminal.getIsla().getCodigo(), terminal.estaActivada());
    }

    @Transactional
    public void rechazar(Long id, String motivo, Sesion administrador) {
        String texto = motivo == null || motivo.isBlank() ? null : motivo.trim();
        pendiente(id).rechazar(administrador.usuarioId(), Fechas.ahora(), texto);
        eventos.publishEvent(new EventosDeActivacion.Resuelta(id));
    }

    /**
     * Público: el equipo canjea el código por la credencial de la terminal. Solo sirve en el
     * navegador que pidió la activación (su secreto), una vez. Los intentos fallidos se guardan
     * aunque la respuesta sea un error: por eso no se deshace la transacción con esas excepciones.
     */
    @Transactional(noRollbackFor = {ReglaDeNegocioException.class, AccesoDenegadoException.class})
    public CredencialResponse canjear(Long id, String secreto, String codigo) {
        SolicitudActivacion solicitud = solicitudes.paraActualizar(id)
                .filter(s -> iguales(s.getSecretoHash(), Secretos.sha256(secreto)))
                .orElseThrow(() -> new AccesoDenegadoException("Esta solicitud no es de este equipo; envía una nueva"));
        if (SolicitudActivacion.RECHAZADA.equals(solicitud.getEstado())) {
            throw new AccesoDenegadoException("El administrador rechazó la activación"
                    + (solicitud.getMotivoRechazo() == null ? "" : ": " + solicitud.getMotivoRechazo()));
        }
        if (!solicitud.estaAbierta(Fechas.ahora())) {
            throw new ReglaDeNegocioException("La solicitud venció o ya se usó; envía una nueva");
        }
        if (SolicitudActivacion.PENDIENTE.equals(solicitud.getEstado())) {
            throw new ReglaDeNegocioException("El administrador aún no aprueba este equipo");
        }
        if (!iguales(solicitud.getCodigoHash(), Secretos.sha256(codigo.trim().toUpperCase()))) {
            int quedan = solicitud.fallar(INTENTOS);
            throw new ReglaDeNegocioException(quedan == 0
                    ? "Código incorrecto. La solicitud se anuló; envía una nueva"
                    : "Código incorrecto. Te quedan " + quedan + (quedan == 1 ? " intento" : " intentos"));
        }
        Terminal terminal = solicitud.getTerminal();
        if (!terminal.estaActiva() || !terminal.getEstacion().estaActiva()) {
            throw new ReglaDeNegocioException("La terminal " + terminal.getCodigo() + " o su estación están inactivas");
        }
        solicitud.usar(Fechas.ahora());
        return terminalService.activarEquipo(terminal);
    }

    /**
     * El administrador le quita la terminal al equipo vinculado (V22): la credencial deja de servir, las
     * sesiones abiertas se cierran y la terminal queda sin activar hasta que otro equipo se active.
     */
    @Transactional
    public TerminalResponse desvincular(Integer terminalId, Sesion administrador) {
        Terminal terminal = terminales.paraActualizar(terminalId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la terminal " + terminalId));
        if (!terminal.estaActivada()) {
            throw new ReglaDeNegocioException("La terminal " + terminal.getCodigo() + " no tiene un equipo vinculado");
        }
        OffsetDateTime ahora = Fechas.ahora();
        solicitudes.usadasDe(terminalId).stream().findFirst()
                .filter(s -> s.getDesvinculadaEn() == null)
                .ifPresent(s -> s.desvincular(administrador.usuarioId(), ahora));
        return terminalService.desvincularEquipo(terminal, ahora);
    }

    /** Los equipos que tuvo la terminal, del más reciente al más antiguo (V22). */
    @Transactional(readOnly = true)
    public List<EquipoResponse> equipos(Integer terminalId) {
        Terminal terminal = terminales.findById(terminalId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la terminal " + terminalId));
        List<SolicitudActivacion> usadas = solicitudes.usadasDe(terminalId);
        Map<Integer, String> nombres = new HashMap<>();
        usuarios.findAllById(usadas.stream().flatMap(s -> Stream.of(s.getResueltaPor(),
                s.getDesvinculadaPor())).filter(Objects::nonNull).distinct().toList())
                .forEach(u -> nombres.put(u.getId(), u.nombreVisible()));
        List<EquipoResponse> lista = new ArrayList<>();
        for (int i = 0; i < usadas.size(); i++) {
            SolicitudActivacion s = usadas.get(i);
            String estado = s.getDesvinculadaEn() != null ? "DESVINCULADO"
                    : i == 0 && terminal.estaActivada() ? "VINCULADO" : "REEMPLAZADO";
            lista.add(new EquipoResponse(s.getId(), s.getReferencia(), estado, nombres.get(s.getResueltaPor()),
                    Fechas.enPeru(s.getResueltaEn()), Fechas.enPeru(s.getUsadaEn()),
                    nombres.get(s.getDesvinculadaPor()), Fechas.enPeru(s.getDesvinculadaEn())));
        }
        return lista;
    }

    private SolicitudActivacion pendiente(Long id) {
        SolicitudActivacion solicitud = solicitudes.paraActualizar(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la solicitud " + id));
        if (!SolicitudActivacion.PENDIENTE.equals(solicitud.getEstado()) || !solicitud.estaAbierta(Fechas.ahora())) {
            throw new ReglaDeNegocioException("Esta solicitud ya fue resuelta o venció");
        }
        return solicitud;
    }

    /** Comparación en tiempo constante: no delata cuántos caracteres coinciden. */
    private static boolean iguales(String esperado, String recibido) {
        return esperado != null && MessageDigest.isEqual(esperado.getBytes(StandardCharsets.UTF_8),
                recibido.getBytes(StandardCharsets.UTF_8));
    }
}
