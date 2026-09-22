package pe.edu.tecsup.grifo.auth.dto;

/** Respuesta del inicio de sesión. El cliente envía el token en la cabecera Authorization. */
public record TokenResponse(String token, String tipo, long expiraEnSegundos, UsuarioResponse usuario) {

    public static TokenResponse bearer(String token, long expiraEnSegundos, UsuarioResponse usuario) {
        return new TokenResponse(token, "Bearer", expiraEnSegundos, usuario);
    }
}
