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

    /** Lo que deja una renovación: quién, en qué sesión de terminal (o null) y el valor de la cookie nueva. */
    public record Renovada(Usuario usuario, SesionTerminal sesion, String nuevoValor) {
    }

    /** Resultado de intentar la rotación: la renovación, o la familia que hay que revocar, o ninguna. */
    private record Intento(Renovada renovada, UUID familiaARevocar) {
    }

    private final SesionDeNavegadorRepository renovaciones;
    private final Duration duracion;
    private final TransactionTemplate aparte;

    public SesionesDeNavegador(SesionDeNavegadorRepository renovaciones,
            @Value("${grifo.sesion.renovacion}") Duration duracion, PlatformTransactionManager transacciones) {
        this.renovaciones = renovaciones;
        this.duracion = duracion;
        this.aparte = new TransactionTemplate(transacciones);
        this.aparte.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /** Abre una familia nueva al ingresar y devuelve el valor de la cookie. Vence a la duración configurada. */
    @Transactional
    public String abrir(Usuario usuario, SesionTerminal sesion) {
        OffsetDateTime ahora = Fechas.ahora();
        return guardar(usuario, sesion, UUID.randomUUID(), ahora, ahora.plus(duracion));
    }

    /**
     * Gasta la cookie y entrega la siguiente. Corre en transacciones propias, nunca en la de quien llama:
     * la primera bloquea la fila (PESSIMISTIC_WRITE) y termina antes de revocar, y la revocación va en otra
     * (REQUIRES_NEW) que queda confirmada aunque la respuesta sea 401. Así la revocación nunca espera un
     * bloqueo que tiene esta misma petición.
     */
    public Renovada rotar(String valor) {
        Intento intento = aparte.execute(tx -> intentar(valor));
        if (intento.familiaARevocar() != null) {
            aparte.executeWithoutResult(tx -> renovaciones.revocarFamilia(intento.familiaARevocar(), Fechas.ahora()));
        }
        if (intento.renovada() == null) {
            throw new CredencialesInvalidasException(VENCIDA);
        }
        return intento.renovada();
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
            return new Intento(null, familia);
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
        actual.usar(ahora);
        String nuevoValor = guardar(usuario, sesion, familia, ahora, actual.getVenceEn());
        // El token y la respuesta se arman fuera de esta transacción: queda cargado lo que leen.
        Hibernate.initialize(usuario.getTrabajador());
        if (sesion != null) {
            Hibernate.initialize(sesion.getTerminal());
            Hibernate.initialize(sesion.getTerminal().getEstacion());
            Hibernate.initialize(sesion.getTerminal().getIsla());
        }
        return new Intento(new Renovada(usuario, sesion, nuevoValor), null);
    }

    private String guardar(Usuario usuario, SesionTerminal sesion, UUID familia, OffsetDateTime ahora,
            OffsetDateTime venceEn) {
        String valor = Secretos.credencial();  // 32 bytes de SecureRandom en Base64 URL
        renovaciones.save(new SesionDeNavegador(usuario, sesion, familia, Secretos.sha256(valor), ahora, venceEn));
        return valor;
    }
}
