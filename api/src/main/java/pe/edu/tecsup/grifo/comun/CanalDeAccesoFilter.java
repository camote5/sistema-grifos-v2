package pe.edu.tecsup.grifo.comun;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Un token con claim can (el enlace por el que se emitió) no sirve por el otro enlace: 401 por el mismo
 * punto de entrada que los demás. Sin can o sin cabecera de canal, pasa.
 */
public class CanalDeAccesoFilter extends OncePerRequestFilter {

    private final AuthenticationEntryPoint entrada;

    public CanalDeAccesoFilter(AuthenticationEntryPoint entrada) {
        this.entrada = entrada;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta,
            FilterChain cadena) throws ServletException, IOException {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        String canal = CanalDeAcceso.de(peticion);
        if (canal != null && auth != null && auth.getPrincipal() instanceof Jwt token) {
            String delToken = token.getClaimAsString(Sesion.CLAIM_CANAL);
            if (delToken != null && !delToken.equals(canal)) {
                SecurityContextHolder.clearContext();
                entrada.commence(peticion, respuesta, new AuthenticationException(
                        "Esta sesión es del otro enlace; vuelve a iniciar sesión") {
                });
                return;
            }
        }
        cadena.doFilter(peticion, respuesta);
    }
}
