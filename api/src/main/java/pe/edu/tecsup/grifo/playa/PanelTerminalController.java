package pe.edu.tecsup.grifo.playa;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Sesion;

/** Panel de la terminal donde se trabaja. OPERADOR y ADMIN, con sesión iniciada en una terminal. */
@RestController
public class PanelTerminalController {

    private final PanelTerminalService servicio;

    public PanelTerminalController(PanelTerminalService servicio) {
        this.servicio = servicio;
    }

    @GetMapping("/api/v1/terminales/actual")
    public PanelTerminal panel(@AuthenticationPrincipal Jwt token) {
        return servicio.panel(Sesion.de(token));
    }
}
