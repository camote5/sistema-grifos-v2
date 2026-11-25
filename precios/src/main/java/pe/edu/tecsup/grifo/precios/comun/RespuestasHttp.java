package pe.edu.tecsup.grifo.precios.comun;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/**
 * 401 y 403 en Problem Details (RFC 9457). Spring Security los rechaza antes de llegar a un controlador, así que
 * {@link ErroresHttp} no los ve.
 */
@Component
public class RespuestasHttp implements AuthenticationEntryPoint, AccessDeniedHandler {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Override
    public void commence(HttpServletRequest peticion, HttpServletResponse respuesta, AuthenticationException e)
            throws IOException {
        escribir(peticion, respuesta, 401, "No autenticado", "Envía un token válido o la clave de servicio");
    }

    @Override
    public void handle(HttpServletRequest peticion, HttpServletResponse respuesta, AccessDeniedException e)
            throws IOException {
        escribir(peticion, respuesta, 403, "Acceso denegado", "Tu rol no tiene permiso para esta operación");
    }

    public void escribir(HttpServletRequest peticion, HttpServletResponse respuesta, int estado, String titulo,
            String detalle) throws IOException {
        Map<String, Object> problema = new LinkedHashMap<>();
        problema.put("type", "about:blank");
        problema.put("title", titulo);
        problema.put("status", estado);
        problema.put("detail", detalle);
        problema.put("instance", peticion.getRequestURI());
        respuesta.setStatus(estado);
        respuesta.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        respuesta.setCharacterEncoding("UTF-8");
        respuesta.getWriter().write(JSON.writeValueAsString(problema));
    }
}
