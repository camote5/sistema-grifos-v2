package pe.edu.tecsup.grifo.auth.dto;

import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalDeSesion;

/**
 * Respuesta del inicio de sesión. El cliente envía el token en la cabecera Authorization.
 * terminal indica desde qué equipo se inició sesión; es null fuera de una terminal.
 */
public record TokenResponse(String token, String tipo, long expiraEnSegundos, UsuarioResponse usuario,
        TerminalDeSesion terminal) {

    public static TokenResponse bearer(String token, long expiraEnSegundos, UsuarioResponse usuario,
            TerminalDeSesion terminal) {
        return new TokenResponse(token, "Bearer", expiraEnSegundos, usuario, terminal);
    }
}
