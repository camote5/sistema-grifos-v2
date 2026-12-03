package pe.edu.tecsup.grifo.comun;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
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
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import pe.edu.tecsup.grifo.auth.LlaveDeFirma;
import pe.edu.tecsup.grifo.central.DuenoDelCentro;
import pe.edu.tecsup.grifo.central.TokensDelCentro;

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

    private final LlaveDeFirma llave;

    public SeguridadConfig(LlaveDeFirma llave) {
        this.llave = llave;
    }

    @Bean
    SecurityFilterChain cadenaDeSeguridad(HttpSecurity http, RespuestasDeSeguridad respuestas,
            @Value("${grifo.openapi.publico:false}") boolean openapiPublico) throws Exception {
        return http
                // API sin sesiones: el token viaja en cada petición, así que CSRF no aplica.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(rutas -> rutas
                        // ---- Públicas ----
                        .requestMatchers(HttpMethod.GET, "/api/salud").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        // La llave pública de firma: verifica tokens, no los crea (4.16).
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/jwks").permitAll()
                        // Ingreso con PIN (v2, 4.2): exigen la credencial de una terminal activa.
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login-pin", "/api/v1/auth/terminal/operadores",
                                "/api/v1/auth/terminal/equipo")
                        .permitAll()
                        // Renovación del navegador (V26): la cookie y la cabecera X-Grifo-Cliente reemplazan
                        // al token; las exige el propio endpoint.
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/renovar-sesion").permitAll()
                        // Activación de equipos: el código del administrador y el secreto del navegador
                        // que lo pidió reemplazan a una cuenta (V14, 4.1).
                        .requestMatchers(HttpMethod.POST, "/api/v1/activacion/solicitudes", "/api/v1/activacion/canje")
                        .permitAll()
                        // Avisos en vivo: el ticket de un solo uso reemplaza al token (4.2).
                        .requestMatchers(HttpMethod.GET, "/api/v1/eventos").permitAll()
                        // Aviso de ms-precios: la clave de servicio (X-Grifo-Servicio) reemplaza al token; la
                        // exige el propio endpoint. nginx bloquea /api/v1/interno/ hacia internet.
                        .requestMatchers(HttpMethod.POST, "/api/v1/interno/precios/aviso").permitAll()
                        // Documento OpenAPI para generar los tipos del front: solo el administrador,
                        // salvo que GRIFO_OPENAPI_PUBLICO=true (por defecto no).
                        .requestMatchers(HttpMethod.GET, "/v3/api-docs", "/v3/api-docs.yaml",
                                "/v3/api-docs/**")
                        .access((auth, ctx) -> openapiPublico ? new AuthorizationDecision(true)
                                : AuthorityAuthorizationManager.hasRole(ADMIN).authorize(auth, ctx))

                        // ---- Permisos por rol (GRIFO-19, matriz de la v2: docs/v2/backend.md, sección 5) ----
                        // Cada endpoint de negocio nuevo debe caer bajo uno de estos prefijos.

                        // Usuarios: solo el administrador.
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/registro").hasRole(ADMIN)
                        .requestMatchers("/api/v1/usuarios/**").hasRole(ADMIN)
                        // Trabajadores: el dueño consulta, el administrador gestiona.
                        .requestMatchers(HttpMethod.GET, "/api/v1/trabajadores/**").hasAnyRole(ADMIN, DUENO)
                        .requestMatchers("/api/v1/trabajadores/**").hasRole(ADMIN)

                        // Reportes: el administrador, el dueño y la cuenta de servicio de la IA.
                        .requestMatchers(HttpMethod.GET, "/api/v1/reportes/**").hasAnyRole(ADMIN, DUENO, REPORTES)
                        // Análisis de IA: solo el servicio los registra; el administrador y el dueño los leen.
                        .requestMatchers(HttpMethod.POST, "/api/v1/analisis-ia").hasRole(REPORTES)
                        .requestMatchers(HttpMethod.GET, "/api/v1/analisis-ia/**").hasAnyRole(ADMIN, DUENO)
                        // Monitoreo en vivo de las estaciones: la app del dueño.
                        .requestMatchers(HttpMethod.GET, "/api/v1/monitoreo/**").hasAnyRole(ADMIN, DUENO)
                        // Novedades de la sede (4.29): el administrador y el dueño.
                        .requestMatchers(HttpMethod.GET, "/api/v1/novedades").hasAnyRole(ADMIN, DUENO)

                        // El panel de la terminal donde se trabaja: quien vende.
                        .requestMatchers(HttpMethod.GET, "/api/v1/terminales/actual").hasAnyRole(ADMIN, OPERADOR)
                        // Terminales y sus sesiones: el dueño consulta, el administrador gestiona.
                        .requestMatchers(HttpMethod.GET, "/api/v1/terminales/**").hasAnyRole(ADMIN, DUENO)
                        .requestMatchers("/api/v1/terminales/**").hasRole(ADMIN)

                        // Bloquear una estación y cambiar un precio son decisiones del dueño (03/12/26): el administrador
                        // de la sede ya no puede. Van antes que las reglas generales de estaciones y productos.
                        .requestMatchers(HttpMethod.POST, "/api/v1/estaciones/*/bloqueo").hasRole(DUENO)
                        .requestMatchers(HttpMethod.PUT, "/api/v1/productos/*/precio").hasRole(DUENO)

                        // El precio de cada estación (ms-precios): lectura del administrador y el dueño.
                        .requestMatchers(HttpMethod.GET, "/api/v1/productos/*/precios-por-estacion")
                        .hasAnyRole(ADMIN, DUENO)

                        // El catálogo oficial de combustibles: el administrador lo usa para habilitar, el dueño lo ve.
                        .requestMatchers(HttpMethod.GET, "/api/v1/combustibles/catalogo").hasAnyRole(ADMIN, DUENO)

                        // Historial de cambios de la configuración (4.11): el administrador y el dueño.
                        .requestMatchers(HttpMethod.GET, "/api/v1/historial-configuracion").hasAnyRole(ADMIN, DUENO)

                        // Configuración e inventario: todos consultan, solo el administrador cambia.
                        .requestMatchers(HttpMethod.GET, CONFIGURACION).hasAnyRole(PERSONAS)
                        .requestMatchers(CONFIGURACION).hasRole(ADMIN)
                        .requestMatchers(HttpMethod.GET, INVENTARIO).hasAnyRole(PERSONAS)
                        .requestMatchers(INVENTARIO).hasRole(ADMIN)

                        // Lecturas de contómetro: las registra el operador en su turno.
                        .requestMatchers(HttpMethod.GET, "/api/v1/lecturas/**").hasAnyRole(PERSONAS)
                        .requestMatchers("/api/v1/lecturas/**").hasAnyRole(ADMIN, OPERADOR)
                        // Despachos: se crean solo al vender (v2); aquí únicamente se consultan.
                        .requestMatchers(HttpMethod.GET, "/api/v1/despachos/**").hasAnyRole(PERSONAS)
                        .requestMatchers("/api/v1/despachos/**").denyAll()

                        // Caja, ventas y comprobantes. El operador abre su caja y vende; el
                        // administrador cierra cajas, anula y reintenta envíos. Cada servicio limita
                        // al operador a lo suyo.
                        // Envíos a SUNAT y descargas del XML y del CDR: solo el administrador y el dueño.
                        .requestMatchers(HttpMethod.GET, "/api/v1/comprobantes/envios", "/api/v1/comprobantes/*/xml",
                                "/api/v1/comprobantes/*/cdr").hasAnyRole(ADMIN, DUENO)
                        .requestMatchers(HttpMethod.GET, CAJA).hasAnyRole(PERSONAS)
                        .requestMatchers(HttpMethod.POST, "/api/v1/ventas", "/api/v1/ventas/cotizacion",
                                "/api/v1/cajas", "/api/v1/cajas/*/movimientos",
                                "/api/v1/cajas/actual/entrega")
                                .hasAnyRole(ADMIN, OPERADOR)
                        .requestMatchers(CAJA).hasRole(ADMIN)

                        // Jornadas (4.14): el operador ve y cierra la suya; el administrador corrige con motivo.
                        .requestMatchers("/api/v1/jornadas/actual", "/api/v1/jornadas/actual/**").hasRole(OPERADOR)
                        .requestMatchers("/api/v1/jornadas/**").hasRole(ADMIN)
                        // Programación, horas del personal y anomalías: solo ADMIN (el dueño no las ve).
                        .requestMatchers("/api/v1/programacion/**", "/api/v1/personal/**").hasRole(ADMIN)

                        // Clientes con crédito: el operador los consulta al vender, el administrador los gestiona.
                        // Líneas de crédito (padrón, estado de cuenta, pagos, adjuntos, descargas): el dueño
                        // consulta y el administrador gestiona. El operador solo ve la línea al consultar un RUC.
                        .requestMatchers(HttpMethod.GET, CREDITO).hasAnyRole(ADMIN, DUENO)
                        .requestMatchers(CREDITO).hasRole(ADMIN)
                        .requestMatchers(HttpMethod.GET, "/api/v1/clientes/**").hasAnyRole(PERSONAS)
                        .requestMatchers("/api/v1/clientes/**").hasRole(ADMIN)

                        // Sesión propia (/auth/yo, /auth/salir, /auth/renovar, ticket de avisos): cualquiera
                        // con token, también el operador cuyo ingreso espera aprobación (ROLE_PENDIENTE).
                        .requestMatchers("/api/v1/auth/**").authenticated()

                        // Todo lo demás: las personas del grifo. La cuenta de servicio no entra.
                        .anyRequest().hasAnyRole(PERSONAS))
                .oauth2ResourceServer(rs -> rs
                        .bearerTokenResolver(resolverDeToken())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(convertidorDeRoles()))
                        .authenticationEntryPoint(respuestas)
                        .accessDeniedHandler(respuestas))
                .addFilterAfter(new CanalDeAccesoFilter(respuestas), BearerTokenAuthenticationFilter.class)
                .exceptionHandling(e -> e
                        .authenticationEntryPoint(respuestas)
                        .accessDeniedHandler(respuestas))
                .build();
    }

    // Roles del negocio, tal como vienen en el claim "rol" del token (v2).
    static final String ADMIN = "ADMIN";
    static final String OPERADOR = "OPERADOR";
    static final String DUENO = "DUENO";
    static final String REPORTES = "REPORTES";
    /** Operador cuyo ingreso a la terminal espera aprobación: solo usa /api/v1/auth/** (4.2). */
    static final String PENDIENTE = "PENDIENTE";

    /** Las personas del grifo; excluye la cuenta de servicio de la IA. */
    static final String[] PERSONAS = {ADMIN, OPERADOR, DUENO};

    /** Empresa, estaciones, productos, precios, tanques, ramales e islas. */
    static final String[] CONFIGURACION = {"/api/v1/empresa", "/api/v1/estaciones/**", "/api/v1/productos/**",
            "/api/v1/tanques/**", "/api/v1/ramales/**", "/api/v1/islas/**"};

    /** Entradas de combustible y mediciones físicas de los tanques (GRIFO-25, 27). */
    static final String[] INVENTARIO = {"/api/v1/recepciones/**", "/api/v1/mediciones/**"};

    /** Cajas de los operadores, ventas y comprobantes electrónicos (v2). */
    /** Lo de las líneas de crédito bajo un cliente (docs/v2/backend.md 4.15). */
    static final String[] CREDITO = {"/api/v1/clientes/*/unidades", "/api/v1/clientes/*/unidades/**",
        "/api/v1/clientes/*/periodos", "/api/v1/clientes/*/cuenta", "/api/v1/clientes/*/pagos",
        "/api/v1/clientes/*/pagos/**", "/api/v1/clientes/*/documentos/**", "/api/v1/clientes/*/devoluciones/**",
        "/api/v1/clientes/*/linea", "/api/v1/clientes/*/comprobantes/**"};
    static final String[] CAJA = {"/api/v1/cajas/**", "/api/v1/ventas/**", "/api/v1/comprobantes/**"};

    /**
     * El token de Authorization, salvo en POST /api/v1/auth/renovar-sesion: ahí manda la cookie, y un
     * token vencido que el navegador todavía envíe no debe impedir renovar (V26).
     */
    private static BearerTokenResolver resolverDeToken() {
        DefaultBearerTokenResolver porDefecto = new DefaultBearerTokenResolver();
        return peticion -> HttpMethod.POST.matches(peticion.getMethod())
                && "/api/v1/auth/renovar-sesion".equals(peticion.getRequestURI()) ? null : porDefecto.resolve(peticion);
    }

    /**
     * Convierte el claim "rol" del token (ej. ADMIN) en la autoridad ROLE_ADMIN de Spring. Un token
     * de ingreso pendiente solo tiene ROLE_PENDIENTE: ninguna ruta de trabajo lo acepta.
     */
    private JwtAuthenticationConverter convertidorDeRoles() {
        JwtGrantedAuthoritiesConverter autoridades = new JwtGrantedAuthoritiesConverter();
        autoridades.setAuthoritiesClaimName(CLAIM_ROL);
        autoridades.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter convertidor = new JwtAuthenticationConverter();
        convertidor.setJwtGrantedAuthoritiesConverter(jwt -> Boolean.TRUE.equals(jwt.getClaimAsBoolean(Sesion.CLAIM_PENDIENTE))
                ? List.<GrantedAuthority>of(new SimpleGrantedAuthority("ROLE_" + PENDIENTE))
                : autoridades.convert(jwt));
        return convertidor;
    }

    @Bean
    JwtEncoder jwtEncoder() {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(llave.llave())));
    }

    /**
     * Además de la firma y el vencimiento, el token solo vale si su usuario sigue activo: al
     * desactivar una cuenta, su sesión se corta en la siguiente petición y no 8 horas después.
     */
    @Bean
    JwtDecoder jwtDecoder(JdbcTemplate jdbc, TokensDelCentro centro, DuenoDelCentro duenos) throws JOSEException {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(llave.llave().toRSAPublicKey())
                .signatureAlgorithm(SignatureAlgorithm.RS256).build();
        OAuth2TokenValidator<Jwt> usuarioActivo = jwt -> {
            Object uid = jwt.getClaim(Sesion.CLAIM_USUARIO);
            List<Boolean> activo = uid instanceof Number n
                    ? jdbc.queryForList("SELECT activo FROM usuario WHERE id = ?", Boolean.class, n.intValue())
                    : List.of();
            return !activo.isEmpty() && activo.getFirst() ? OAuth2TokenValidatorResult.success()
                    : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "La cuenta está desactivada",
                            null));
        };
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(JwtValidators.createDefault(), usuarioActivo));
        // Los tokens del dueño los firma ms-central con otra llave (4.20): se verifican con la suya. Un token que
        // diga ser del centro sin serlo falla en esa verificación; nunca se prueba con la llave de la sede.
        return token -> centro.activo() && TokensDelCentro.diceSerDelCentro(token) ? centro.aceptar(token, duenos)
                : decoder.decode(token);
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
