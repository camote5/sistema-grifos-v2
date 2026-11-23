package pe.edu.tecsup.grifo.auth;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.hibernate.Hibernate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.Secretos;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.usuario.Usuario;

/**
 * Cookies de renovación del navegador (V26, docs/v2/backend.md 4.2). Cada ingreso abre una familia; cada
 * renovación gasta la cookie y entrega otra de la misma familia, que vence cuando vencía la primera. Una
 * cookie gastada que vuelve a llegar fue copiada: se revoca la familia entera, también la última emitida.
 */
@Service
public class SesionesDeNavegador {

    private static final String VENCIDA = "Tu sesión venció; vuelve a iniciar sesión";

    /** El valor de una cookie recién emitida y cuándo vence su familia (para su Max-Age). */
    public record CookieNueva(String valor, OffsetDateTime venceEn) {
    }

    /**
     * Lo que deja una renovación: quién, en qué sesión de terminal (o null), el valor de la cookie nueva y
     * cuándo vence su familia.
     */
    public record Renovada(Usuario usuario, SesionTerminal sesion, String nuevoValor, OffsetDateTime venceEn) {
    }

    /**
     * Resultado de intentar la rotación: la renovación, o la familia que hay que revocar, o ninguna. Si la
     * cookie llegó reusada, también la sesión de terminal que hay que cerrar (o null).
     */
    private record Intento(Renovada renovada, UUID familiaARevocar, Long sesionACerrar) {

        Intento(Renovada renovada, UUID familiaARevocar) {
            this(renovada, familiaARevocar, null);
        }
    }

    private final SesionDeNavegadorRepository renovaciones;
    private final Duration duracion;
    /** Duración del token de la sesión de terminal, para leer su vencimiento. */
    private final Duration duracionToken;
    private final TransactionTemplate aparte;

    public SesionesDeNavegador(SesionDeNavegadorRepository renovaciones,
            @Value("${grifo.sesion.renovacion}") Duration duracion,
            @Value("${grifo.jwt.duracion}") Duration duracionToken, PlatformTransactionManager transacciones) {
        this.renovaciones = renovaciones;
        this.duracion = duracion;
        this.duracionToken = duracionToken;
        this.aparte = new TransactionTemplate(transacciones);
        this.aparte.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * Abre una familia nueva al ingresar. Vence a la duración configurada, y en una terminal nunca después
     * que su sesión. Una sesión de terminal tiene una sola familia en toda su vida: otra apertura responde 409,
     * también si la anterior se revocó (por robo de la cookie): para volver hay que ingresar de nuevo.
     */
    @Transactional
    public CookieNueva abrir(Usuario usuario, SesionTerminal sesion) {
        OffsetDateTime ahora = Fechas.ahora();
        OffsetDateTime venceEn = ahora.plus(duracion);
        if (sesion != null) {
            renovaciones.bloquearSesionTerminal(sesion.getId());
            if (renovaciones.existsBySesionTerminalId(sesion.getId())) {
                throw new DatoDuplicadoException(
                        "Esta sesión ya tiene su renovación en el navegador; renueva con POST /auth/renovar-sesion");
            }
            OffsetDateTime venceSesion = sesion.vencimiento(duracionToken);
            venceEn = venceSesion.isBefore(venceEn) ? venceSesion : venceEn;
        }
        return new CookieNueva(guardar(usuario, sesion, UUID.randomUUID(), ahora, venceEn), venceEn);
    }

    /**
     * Gasta la cookie y entrega la siguiente. Corre en transacciones propias, nunca en la de quien llama:
     * la primera bloquea la fila (PESSIMISTIC_WRITE) y termina antes de revocar, y la revocación va en otra
     * (REQUIRES_NEW) que queda confirmada aunque la respuesta sea 401. Así la revocación nunca espera un
     * bloqueo que tiene esta misma petición. Si la cookie llegó reusada, esa misma transacción cierra la
     * sesión de terminal ligada como REVOCADA (V28): el operador vuelve a ingresar con su PIN y el token de
     * acceso que tenga quien copió la cookie ya no vende. Primero la sesión y luego las cookies, el mismo
     * orden que al salir, para no cruzar bloqueos.
     */
    public Renovada rotar(String valor) {
        Intento intento = aparte.execute(tx -> intentar(valor));
        if (intento.familiaARevocar() != null) {
            aparte.executeWithoutResult(tx -> {
                OffsetDateTime ahora = Fechas.ahora();
                if (intento.sesionACerrar() != null) {
                    renovaciones.cerrarSesionTerminal(intento.sesionACerrar(), ahora, SesionTerminal.REVOCADA);
                }
                renovaciones.revocarFamilia(intento.familiaARevocar(), ahora);
            });
        }
        if (intento.renovada() == null) {
            throw new CredencialesInvalidasException(VENCIDA);
        }
        return intento.renovada();
    }

    /** El rol del dueño de la cookie, sin gastarla; null si no existe (para validar el enlace antes de rotar). */
    @Transactional(readOnly = true)
    public String rolDe(String valor) {
        if (valor == null || valor.isBlank()) {
            return null;
        }
        return renovaciones.findByTokenHash(Secretos.sha256(valor))
                .map(s -> s.getUsuario().getRol().getCodigo()).orElse(null);
    }

    /** Revoca la familia de esta cookie, si existe (al salir). */
    @Transactional
    public void revocarFamiliaDe(String valor) {
        if (valor == null || valor.isBlank()) {
            return;
        }
        renovaciones.findByTokenHash(Secretos.sha256(valor))
                .ifPresent(s -> renovaciones.revocarFamilia(s.getFamilia(), Fechas.ahora()));
    }

    /** Revoca las cookies de una sesión de terminal (al cerrarla, rechazarla o desvincular el equipo). */
    @Transactional
    public void revocarDeSesionTerminal(Long sesionId) {
        renovaciones.revocarDeSesionTerminal(sesionId, Fechas.ahora());
    }

    /** Revoca todas las cookies de un usuario (al desactivarlo o cambiar su contraseña). */
    @Transactional
    public void revocarDeUsuario(Integer usuarioId) {
        renovaciones.revocarDeUsuario(usuarioId, Fechas.ahora());
    }

    private Intento intentar(String valor) {
        SesionDeNavegador actual = renovaciones.paraRotar(Secretos.sha256(valor)).orElse(null);
        if (actual == null) {
            return new Intento(null, null);
        }
        UUID familia = actual.getFamilia();
        // Gastada, o de una familia ya revocada (una rotación que se cruzó con la revocación): copiada.
        if (actual.gastada() || renovaciones.existsByFamiliaAndRevocadoEnIsNotNull(familia)) {
            SesionTerminal sesion = actual.getSesionTerminal();
            return new Intento(null, familia, sesion == null ? null : sesion.getId());
        }
        OffsetDateTime ahora = Fechas.ahora();
        if (!actual.getVenceEn().isAfter(ahora)) {
            return new Intento(null, null);
        }
        Usuario usuario = actual.getUsuario();
        SesionTerminal sesion = actual.getSesionTerminal();
        if (!usuario.estaActivo() || (sesion != null && !sesion.estaAbierta())) {
            return new Intento(null, familia);
        }
        // Sesión de terminal vencida o terminal desactivada: no se renueva, pero no es señal de robo.
        if (sesion != null && (!sesion.vencimiento(duracionToken).isAfter(ahora)
                || !sesion.getTerminal().estaActiva())) {
            return new Intento(null, null);
        }
        actual.usar(ahora);
        String nuevoValor = guardar(usuario, sesion, familia, ahora, actual.getVenceEn());
        // El token y la respuesta se arman fuera de esta transacción: queda cargado lo que leen.
        Hibernate.initialize(usuario.getTrabajador());
        if (sesion != null) {
            Hibernate.initialize(sesion.getTerminal());
            Hibernate.initialize(sesion.getTerminal().getEstacion());
            Hibernate.initialize(sesion.getTerminal().getIsla());
        }
        return new Intento(new Renovada(usuario, sesion, nuevoValor, actual.getVenceEn()), null);
    }

    private String guardar(Usuario usuario, SesionTerminal sesion, UUID familia, OffsetDateTime ahora,
            OffsetDateTime venceEn) {
        String valor = Secretos.credencial();  // 32 bytes de SecureRandom en Base64 URL
        renovaciones.save(new SesionDeNavegador(usuario, sesion, familia, Secretos.sha256(valor), ahora, venceEn));
        return valor;
    }
}
