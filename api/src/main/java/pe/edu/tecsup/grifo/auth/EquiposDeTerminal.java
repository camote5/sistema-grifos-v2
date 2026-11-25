package pe.edu.tecsup.grifo.auth;

import java.time.Clock;
import java.time.LocalTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.auth.dto.EquipoDeTerminal;
import pe.edu.tecsup.grifo.auth.dto.EquipoDeTerminal.TurnoDelMomento;
import pe.edu.tecsup.grifo.isla.Isla;
import pe.edu.tecsup.grifo.terminal.Terminal;
import pe.edu.tecsup.grifo.turno.Turno;
import pe.edu.tecsup.grifo.turno.TurnoRepository;

/** Describe el equipo a partir de su credencial, para la pantalla de ingreso de la terminal. */
@Service
public class EquiposDeTerminal {

    private final AuthService autenticacion;
    private final TurnoRepository turnos;
    private final Clock reloj;

    public EquiposDeTerminal(AuthService autenticacion, TurnoRepository turnos, Clock reloj) {
        this.autenticacion = autenticacion;
        this.turnos = turnos;
        this.reloj = reloj;
    }

    /** 403 si la credencial no es de una terminal activa (el mismo mensaje que el listado de operadores). */
    @Transactional(readOnly = true)
    public EquipoDeTerminal de(String credencial) {
        Terminal terminal = autenticacion.terminalActiva(credencial);
        Isla isla = terminal.getIsla();
        List<Short> mangueras = isla == null ? List.of() : isla.getSurtidores().stream()
                .flatMap(s -> s.getMangueras().stream()).filter(m -> m.estaActiva()).map(m -> m.getNumero()).sorted()
                .toList();
        LocalTime ahora = LocalTime.now(reloj);
        TurnoDelMomento turno = turnos.findAll().stream().filter(t -> t.incluye(ahora)).findFirst()
                .map(TurnoDelMomento::de).orElse(null);
        return new EquipoDeTerminal(terminal.getId(), terminal.getCodigo(), terminal.getNombre(),
                isla == null ? null : isla.getCodigo(), terminal.getEstacion().getCodigo(),
                terminal.getEstacion().getNombre(), mangueras, turno);
    }
}
