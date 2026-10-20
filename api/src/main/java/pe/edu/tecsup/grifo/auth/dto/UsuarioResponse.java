package pe.edu.tecsup.grifo.auth.dto;

import pe.edu.tecsup.grifo.usuario.Usuario;

/**
 * Datos públicos de un usuario. Nunca incluye el hash de la contraseña. nombre es el del
 * trabajador vinculado (o el usuario, si no tiene): es lo que muestran las pantallas.
 */
public record UsuarioResponse(Integer id, String username, String nombre, String email, String rol, boolean activo) {

    public static UsuarioResponse de(Usuario usuario) {
        return new UsuarioResponse(usuario.getId(), usuario.getUsername(), usuario.nombreVisible(),
                usuario.getEmail(), usuario.getRol().getCodigo(), usuario.estaActivo());
    }
}
