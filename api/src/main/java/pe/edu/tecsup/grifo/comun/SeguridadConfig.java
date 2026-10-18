package pe.edu.tecsup.grifo.comun;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Seguridad de la API: inicio de sesión (GRIFO-18) y permisos por rol (GRIFO-19).
 *
 * Autenticación sin estado con tokens JWT: la API firma el token al iniciar sesión y lo
 * verifica en cada petición. No hay sesiones en el servidor, así que el panel Django y la
 * app Kotlin usan exactamente el mismo mecanismo: la cabecera Authorization: Bearer <token>.
 */
@Configuration
public class SeguridadConfig {

    /** Nombre del claim del token que lleva el rol del usuario. */
    public static final String CLAIM_ROL = "rol";

    private final SecretKey clave;

    public SeguridadConfig(@Value("${grifo.jwt.secreto}") String secreto) {
        byte[] bytes = secreto.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException(
                    "grifo.jwt.secreto debe tener al menos 32 bytes para firmar con HS256");
        }
        this.clave = new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    SecurityFilterChain cadenaDeSeguridad(HttpSecurity http, RespuestasDeSeguridad respuestas)
            throws Exception {
        return http
                // API sin sesiones: el token viaja en cada petición, así que CSRF no aplica.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(rutas -> rutas
                        // ---- Públicas ----
                        .requestMatchers(HttpMethod.GET, "/api/salud").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()

                        // ---- Permisos por rol (GRIFO-19) ----
                        // La tabla completa está en api/README.md. Cada endpoint de negocio
                        // nuevo debe caer bajo uno de estos prefijos para quedar protegido.

                        // Usuarios, reportes: solo el administrador.
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/registro").hasRole(ADMIN)
                        .requestMatchers("/api/v1/usuarios/**", "/api/v1/reportes/**").hasRole(ADMIN)

                        // Configuración del grifo: todos la consultan, solo el administrador la cambia.
                        .requestMatchers(HttpMethod.GET, CONFIGURACION).authenticated()
                        .requestMatchers(CONFIGURACION).hasRole(ADMIN)

                        // Inventario de combustible: todos lo consultan, solo el administrador lo registra.
                        .requestMatchers(HttpMethod.GET, INVENTARIO).authenticated()
                        .requestMatchers(INVENTARIO).hasRole(ADMIN)

                        // Operación en la isla: el playero registra; el cajero consulta para cobrar.
                        .requestMatchers(HttpMethod.GET, ISLA).hasAnyRole(ADMIN, CAJERO, PLAYERO)
                        .requestMatchers(ISLA).hasAnyRole(ADMIN, PLAYERO)

                        // Caja y ventas: el cajero.
                        .requestMatchers(CAJA).hasAnyRole(ADMIN, CAJERO)

                        // Clientes con crédito: el cajero consulta, el administrador los gestiona.
                        .requestMatchers(HttpMethod.GET, "/api/v1/clientes/**").hasAnyRole(ADMIN, CAJERO)
                        .requestMatchers("/api/v1/clientes/**").hasRole(ADMIN)

                        // Todo lo demás, por ejemplo /api/v1/auth/yo: cualquier usuario con sesión.
                        .anyRequest().authenticated())
                .oauth2ResourceServer(rs -> rs
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(convertidorDeRoles()))
                        .authenticationEntryPoint(respuestas)
                        .accessDeniedHandler(respuestas))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(respuestas)
                        .accessDeniedHandler(respuestas))
                .build();
    }

    // Roles del negocio, tal como vienen en el claim "rol" del token.
    static final String ADMIN = "ADMIN";
    static final String CAJERO = "CAJERO";
    static final String PLAYERO = "PLAYERO";

    /** Productos, precios, tanques e islas (GRIFO-24, 27, 28, 31, 34). */
    static final String[] CONFIGURACION = {
            "/api/v1/productos/**", "/api/v1/tanques/**", "/api/v1/islas/**"};

    /** Entradas de combustible y mediciones físicas de los tanques (GRIFO-25, 27). */
    static final String[] INVENTARIO = {"/api/v1/recepciones/**", "/api/v1/mediciones/**"};

    /** Lo que ocurre en la isla: lecturas de contómetro y despachos (GRIFO-32, 37, 38). */
    static final String[] ISLA = {"/api/v1/lecturas/**", "/api/v1/despachos/**"};

    /** Turnos de caja, ventas y medios de pago (GRIFO-43 a 50). */
    static final String[] CAJA = {"/api/v1/ventas/**", "/api/v1/turnos-caja/**"};

    /** Convierte el claim "rol" del token (ej. ADMIN) en la autoridad ROLE_ADMIN de Spring. */
    private JwtAuthenticationConverter convertidorDeRoles() {
        JwtGrantedAuthoritiesConverter autoridades = new JwtGrantedAuthoritiesConverter();
        autoridades.setAuthoritiesClaimName(CLAIM_ROL);
        autoridades.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter convertidor = new JwtAuthenticationConverter();
        convertidor.setJwtGrantedAuthoritiesConverter(autoridades);
        return convertidor;
    }

    @Bean
    JwtEncoder jwtEncoder() {
        return new NimbusJwtEncoder(new ImmutableSecret<>(clave));
    }

    @Bean
    JwtDecoder jwtDecoder() {
        return NimbusJwtDecoder.withSecretKey(clave).macAlgorithm(MacAlgorithm.HS256).build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
