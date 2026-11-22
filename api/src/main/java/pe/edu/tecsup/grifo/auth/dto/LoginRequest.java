package pe.edu.tecsup.grifo.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * terminal es la credencial del equipo registrado (v2). El panel la envía cuando el navegador es
 * una terminal activada; un OPERADOR no puede entrar sin ella. desdeTerminal: el navegador pide que la
 * credencial se tome de su cookie (la pantalla de la terminal); sin eso el ingreso es del panel.
 */
public record LoginRequest(
        @NotBlank(message = "El usuario es obligatorio") String username,
        @NotBlank(message = "La contraseña es obligatoria") String password,
        @Size(max = 100, message = "La credencial de la terminal no es válida") String terminal,
        Boolean desdeTerminal) {

    public LoginRequest(String username, String password) {
        this(username, password, null, null);
    }

    public LoginRequest(String username, String password, String terminal) {
        this(username, password, terminal, null);
    }
}
