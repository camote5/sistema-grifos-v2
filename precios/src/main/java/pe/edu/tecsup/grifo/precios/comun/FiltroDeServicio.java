package pe.edu.tecsup.grifo.precios.comun;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Autentica a la API como servicio (ROLE_SERVICIO) cuando X-Grifo-Servicio trae la clave compartida, comparada en
 * tiempo constante. Si la cabecera viene y no coincide (o no hay clave configurada), responde 401 sin seguir.
 */
public class FiltroDeServicio extends OncePerRequestFilter {

    public static final String CABECERA = "X-Grifo-Servicio";

    private final byte[] clave;
    private final RespuestasHttp respuestas;

    public FiltroDeServicio(String clave, RespuestasHttp respuestas) {
        this.clave = clave == null ? new byte[0] : clave.getBytes(StandardCharsets.UTF_8);
        this.respuestas = respuestas;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        String enviada = peticion.getHeader(CABECERA);
        if (enviada == null) {
            cadena.doFilter(peticion, respuesta);
            return;
        }
        boolean coincide = clave.length > 0
                && MessageDigest.isEqual(enviada.getBytes(StandardCharsets.UTF_8), clave);
        if (!coincide) {
            respuestas.escribir(peticion, respuesta, 401, "No autenticado", "La clave de servicio no es válida");
            return;
        }
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken
                .authenticated("servicio", null, List.of(new SimpleGrantedAuthority("ROLE_SERVICIO"))));
        cadena.doFilter(peticion, respuesta);
    }
}
