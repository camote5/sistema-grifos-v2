package pe.edu.tecsup.grifo.comun;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Por cuál de los dos enlaces entra el navegador (docs/v2/backend.md 4.1). nginx pone la cabecera
 * X-Grifo-Canal según el puerto; sin ella (desarrollo) no se restringe nada. Solo se aplica a clientes
 * navegador: la app móvil no cambia.
 */
public final class CanalDeAcceso {

    public static final String CABECERA = "X-Grifo-Canal";
    public static final String ADMIN = "admin";
    public static final String TERMINAL = "terminal";

    private CanalDeAcceso() {
    }

    /** El canal de la petición si es uno de los dos conocidos; si no, null. */
    public static String de(HttpServletRequest peticion) {
        String valor = peticion.getHeader(CABECERA);
        return ADMIN.equals(valor) || TERMINAL.equals(valor) ? valor : null;
    }

    /** Por el enlace admin solo ADMIN y DUENO; por el de terminales solo OPERADOR. */
    public static void exigirRol(String canal, String rol) {
        boolean operador = "OPERADOR".equals(rol);
        if (ADMIN.equals(canal) && operador) {
            throw new AccesoDenegadoException("Los operadores entran por el enlace de terminales.");
        }
        if (TERMINAL.equals(canal) && !operador) {
            throw new AccesoDenegadoException(
                    "El administrador y el dueño entran por su propio enlace, no por el de terminales.");
        }
    }
}
