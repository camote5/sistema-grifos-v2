package pe.edu.tecsup.grifo.precios.comun;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import java.util.List;

/**
 * Quién puede qué. Usuarios: tokens RS256 de la API verificados con su JWKS (emisor grifo-api, rol en la claim
 * {@code rol}). La API: clave compartida en X-Grifo-Servicio, solo para leer los precios vigentes y el panorama interno
 * ({@code /interno/panorama}, que el centro retransmite al dueño).
 * Escritura solo DUENO; lectura DUENO y ADMIN.
 */
@Configuration
public class SeguridadConfig {

    public static final String EMISOR = "grifo-api";
    static final String DUENO = "DUENO";
    static final String ADMIN = "ADMIN";
    static final String SERVICIO = "SERVICIO";

    @Bean
    SecurityFilterChain cadena(HttpSecurity http, RespuestasHttp respuestas,
            @Value("${grifo.precios.clave-servicio:}") String claveDeServicio) throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new FiltroDeServicio(claveDeServicio, respuestas), BearerTokenAuthenticationFilter.class)
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(convertidorDeRoles()))
                        .authenticationEntryPoint(respuestas))
                .exceptionHandling(e -> e.authenticationEntryPoint(respuestas).accessDeniedHandler(respuestas))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health/**").permitAll()
                        // la API lee lo nuevo; las personas, los de una sede
                        .requestMatchers(HttpMethod.GET, "/api/v1/precios/vigentes")
                        .hasAnyRole(SERVICIO, DUENO, ADMIN)
                        // el panorama de precios (solo lectura): la API con su clave, el dueño con su token
                        .requestMatchers(HttpMethod.GET, "/api/v1/interno/panorama").hasRole(SERVICIO)
                        .requestMatchers(HttpMethod.GET, "/api/v1/panorama").hasRole(DUENO)
                        // escritura: solo el dueño
                        .requestMatchers(HttpMethod.POST, "/api/v1/precios/manual", "/api/v1/calculos/*/forzar",
                                "/api/v1/fuentes/petroperu/revisar", "/api/v1/sedes", "/api/v1/precios/emergencia",
                                "/api/v1/precios/emergencia/*/*/liberar")
                        .hasRole(DUENO)
                        .requestMatchers(HttpMethod.PUT, "/api/v1/parametros/*/*", "/api/v1/sedes/*").hasRole(DUENO)
                        // las sedes y lo que requiere intervención son del dueño
                        .requestMatchers(HttpMethod.GET, "/api/v1/sedes", "/api/v1/intervencion").hasRole(DUENO)
                        // lectura: dueño y administrador
                        .requestMatchers(HttpMethod.GET, "/api/v1/calculos", "/api/v1/parametros", "/api/v1/fuentes")
                        .hasAnyRole(DUENO, ADMIN)
                        .anyRequest().denyAll());
        return http.build();
    }

    /** La claim «rol» (DUENO) pasa a la autoridad ROLE_DUENO. */
    private JwtAuthenticationConverter convertidorDeRoles() {
        JwtAuthenticationConverter convertidor = new JwtAuthenticationConverter();
        convertidor.setJwtGrantedAuthoritiesConverter(jwt -> {
            String rol = jwt.getClaimAsString("rol");
            return rol == null ? List.<GrantedAuthority>of() : List.of(new SimpleGrantedAuthority("ROLE_" + rol));
        });
        return convertidor;
    }

    /**
     * Verifica con el JWKS de quien firma (con tiempos de espera y llaves guardadas) y exige su emisor: grifo-api si
     * es una API, grifo-central si los tokens del dueño los firma ms-central (GRIFO_JWT_EMISOR).
     */
    @Bean
    JwtDecoder jwtDecoder(@Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwks,
            @Value("${grifo.jwt.emisor:" + EMISOR + "}") String emisor) {
        return DecodificadorDeTokens.crear(jwks, emisor == null || emisor.isBlank() ? EMISOR : emisor.strip());
    }
}
