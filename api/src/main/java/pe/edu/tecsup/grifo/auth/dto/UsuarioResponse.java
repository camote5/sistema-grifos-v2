package pe.edu.tecsup.grifo.auth.dto;

import pe.edu.tecsup.grifo.usuario.Usuario;

/** Datos públicos de un usuario. Nunca incluye el hash de la contraseña. */
public record UsuarioResponse(Integer id, String username, String email, String rol, boolean activo) {

    public static UsuarioResponse de(Usuario usuario) {
        return new UsuarioResponse(usuario.getId(), usuario.getUsername(), usuario.getEmail(),
                usuario.getRol().getCodigo(), usuario.estaActivo());
    }
}
