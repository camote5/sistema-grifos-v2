package pe.edu.tecsup.grifo.central.comun;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import pe.edu.tecsup.grifo.central.sede.ClavesDeCelda;

/**
 * Quién puede qué en ms-central. El dueño: tokens RS256 que firma el propio servicio (emisor grifo-central, rol DUENO).
 * Las celdas: su código y su clave en las cabeceras X-Grifo-Celda y X-Grifo-Celda-Clave (ROLE_CELDA), solo para latir.
 */
@Configuration
public class SeguridadConfig {

    public static final String EMISOR = "grifo-central";
    public static final String CLAIM_ROL = "rol";
    /** El id del dueño en el centro. No es el «uid» de una sede: cada celda pone el suyo al aceptar el token. */
    public static final String CLAIM_DUENO = "did";
    public static final String DUENO = "DUENO";
    public static final String CELDA = "CELDA";

    @Bean
    SecurityFilterChain cadena(HttpSecurity http, RespuestasHttp respuestas, ClavesDeCelda clavesDeCelda)
            throws Exception {
        http.csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new FiltroDeCelda(clavesDeCelda::coincide, respuestas),
                        BearerTokenAuthenticationFilter.class)
                .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(convertidorDeRoles()))
                        .authenticationEntryPoint(respuestas))
                .exceptionHandling(e -> e.authenticationEntryPoint(respuestas).accessDeniedHandler(respuestas))
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/actuator/health/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/jwks").permitAll()
                        // lo que hace una celda
                        .requestMatchers("/api/v1/celdas/**").hasRole(CELDA)
                        // todo lo demás es del dueño
                        .requestMatchers("/api/v1/auth/**", "/api/v1/sedes", "/api/v1/sedes/**").hasRole(DUENO)
                        // la puerta del dueño: las rutas que su app ya usaba contra una sede (4.23)
                        .requestMatchers("/api/v1/monitoreo/**", "/api/v1/estaciones/*/bloqueo", "/api/v1/reportes/serie",
                                "/api/v1/reportes/serie/dias", "/api/v1/reportes/meses", "/api/v1/productos",
                                "/api/v1/productos/**").hasRole(DUENO)
                        // el panorama de precios (alertas y pronóstico), de solo lectura
                        .requestMatchers(HttpMethod.GET, "/api/v1/precios/panorama").hasRole(DUENO)
                        // las novedades de todas las sedes, de la base del centro (4.29)
                        .requestMatchers(HttpMethod.GET, "/api/v1/novedades").hasRole(DUENO)
                        .anyRequest().denyAll());
        return http.build();
    }

    private JwtAuthenticationConverter convertidorDeRoles() {
        JwtAuthenticationConverter convertidor = new JwtAuthenticationConverter();
        convertidor.setJwtGrantedAuthoritiesConverter(jwt -> {
            String rol = jwt.getClaimAsString(CLAIM_ROL);
            return rol == null ? List.<GrantedAuthority>of() : List.of(new SimpleGrantedAuthority("ROLE_" + rol));
        });
        return convertidor;
    }

    @Bean
    JwtEncoder jwtEncoder(LlaveDeFirma llave) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(llave.llave())));
    }

    /** Firma, vencimiento, emisor y que la cuenta siga activa: desactivarla corta su sesión en la siguiente petición. */
    @Bean
    JwtDecoder jwtDecoder(LlaveDeFirma llave, JdbcTemplate jdbc) throws JOSEException {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(llave.llave().toRSAPublicKey())
                .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        OAuth2TokenValidator<Jwt> cuentaActiva = jwt -> {
            Object id = jwt.getClaim(CLAIM_DUENO);
            List<Boolean> activo = id instanceof Number n
                    ? jdbc.queryForList("SELECT activo FROM dueno WHERE id = ?", Boolean.class, n.intValue())
                    : List.of();
            return !activo.isEmpty() && activo.getFirst() ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "La cuenta está desactivada", null));
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefaultWithIssuer(EMISOR),
                cuentaActiva));
        return decoder;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
