package pe.edu.tecsup.grifo.auth.dto;

import pe.edu.tecsup.grifo.usuario.Usuario;

/** Lo que muestra la pantalla de ingreso de una terminal por cada operador: solo su nombre. */
public record OperadorDeTerminal(Integer usuarioId, String nombre) {

    public static OperadorDeTerminal de(Usuario usuario) {
        return new OperadorDeTerminal(usuario.getId(), usuario.nombreVisible());
    }
}
