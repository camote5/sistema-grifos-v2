package pe.edu.tecsup.grifo.central.comun;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.function.BiPredicate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Autentica a una celda (ROLE_CELDA; el principal es el código de su sede) cuando X-Grifo-Celda y X-Grifo-Celda-Clave
 * coinciden con una sede activa. Si las cabeceras vienen y no coinciden, responde 401 sin seguir.
 */
public class FiltroDeCelda extends OncePerRequestFilter {

    public static final String CELDA = "X-Grifo-Celda";
    public static final String CLAVE = "X-Grifo-Celda-Clave";

    private final BiPredicate<String, String> verificador;
    private final RespuestasHttp respuestas;

    public FiltroDeCelda(BiPredicate<String, String> verificador, RespuestasHttp respuestas) {
        this.verificador = verificador;
        this.respuestas = respuestas;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest peticion, HttpServletResponse respuesta, FilterChain cadena)
            throws ServletException, IOException {
        String celda = peticion.getHeader(CELDA);
        String clave = peticion.getHeader(CLAVE);
        if (celda == null && clave == null) {
            cadena.doFilter(peticion, respuesta);
            return;
        }
        if (celda == null || clave == null || !verificador.test(celda, clave)) {
            respuestas.escribir(peticion, respuesta, 401, "No autenticado", "La clave de la sede no es válida");
            return;
        }
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken
                .authenticated(celda, null, List.of(new SimpleGrantedAuthority("ROLE_" + SeguridadConfig.CELDA))));
        cadena.doFilter(peticion, respuesta);
    }
}
