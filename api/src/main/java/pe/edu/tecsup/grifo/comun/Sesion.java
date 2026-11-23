package pe.edu.tecsup.grifo.comun;

import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Quién hace la petición, según su token. terminalId, sesionId y estacionId solo vienen cuando
 * el usuario inició sesión desde una terminal registrada (docs/v2/backend.md, 4.2).
 */
public record Sesion(Integer usuarioId, String username, String rol, Integer terminalId, Long sesionId,
        Short estacionId) {

    public static final String CLAIM_USUARIO = "uid";
    public static final String CLAIM_TERMINAL = "tid";
    public static final String CLAIM_SESION = "sid";
    public static final String CLAIM_ESTACION = "est";
    /** true mientras el ingreso a la terminal espera la aprobación del administrador (4.2). */
    public static final String CLAIM_PENDIENTE = "pen";
    /** true en los tokens emitidos al navegador (V26): se renuevan solo con la cookie, no con /auth/renovar. */
    public static final String CLAIM_NAVEGADOR = "nav";

    /** El enlace (admin o terminal) por el que entró el navegador; el token solo sirve por él (4.1). */
    public static final String CLAIM_CANAL = "can";

    public static Sesion de(Jwt token) {
        Number terminal = token.getClaim(CLAIM_TERMINAL);
        Number sesion = token.getClaim(CLAIM_SESION);
        Number estacion = token.getClaim(CLAIM_ESTACION);
        return new Sesion(((Number) token.getClaim(CLAIM_USUARIO)).intValue(), token.getSubject(),
                token.getClaimAsString(SeguridadConfig.CLAIM_ROL),
                terminal == null ? null : terminal.intValue(),
                sesion == null ? null : sesion.longValue(),
                estacion == null ? null : estacion.shortValue());
    }

    public boolean enTerminal() {
        return sesionId != null;
    }

    public boolean esAdmin() {
        return "ADMIN".equals(rol);
    }
}
