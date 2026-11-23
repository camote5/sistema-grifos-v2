package pe.edu.tecsup.grifo.comun;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * Respuestas 401 y 403 en formato Problem Details (RFC 9457), igual que el resto de errores
 * de la API (GRIFO-19). Spring Security rechaza estas peticiones antes de llegar a un
 * controlador, así que ManejadorDeErrores no las ve: sin esta clase saldrían sin cuerpo.
 */
@Component
public class RespuestasDeSeguridad implements AuthenticationEntryPoint, AccessDeniedHandler {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Sin token, con un token alterado o vencido. */
    @Override
    public void commence(HttpServletRequest peticion, HttpServletResponse respuesta,
            AuthenticationException e) throws IOException {
        String detalle = e instanceof CanalDeAcceso.SesionDeOtroEnlaceException ? e.getMessage()
                : "Inicia sesión y envía el token en la cabecera Authorization";
        escribir(peticion, respuesta, HttpStatus.UNAUTHORIZED, "No autenticado", detalle);
    }

    /** Con un token válido, pero el rol no tiene permiso para la operación. */
    @Override
    public void handle(HttpServletRequest peticion, HttpServletResponse respuesta,
            AccessDeniedException e) throws IOException {
        escribir(peticion, respuesta, HttpStatus.FORBIDDEN, "Acceso denegado",
                "Tu rol no tiene permiso para esta operación");
    }

    private static void escribir(HttpServletRequest peticion, HttpServletResponse respuesta,
            HttpStatus estado, String titulo, String detalle) throws IOException {
        Map<String, Object> problema = new LinkedHashMap<>();
        problema.put("type", "about:blank");
        problema.put("title", titulo);
        problema.put("status", estado.value());
        problema.put("detail", detalle);
        problema.put("instance", peticion.getRequestURI());

        respuesta.setStatus(estado.value());
        respuesta.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        respuesta.setCharacterEncoding("UTF-8");
        respuesta.getWriter().write(JSON.writeValueAsString(problema));
    }
}
