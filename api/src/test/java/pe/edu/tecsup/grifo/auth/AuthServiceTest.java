package pe.edu.tecsup.grifo.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import pe.edu.tecsup.grifo.auth.dto.LoginRequest;
import pe.edu.tecsup.grifo.auth.dto.RegistroRequest;
import pe.edu.tecsup.grifo.auth.dto.TokenResponse;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.terminal.Terminal;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.usuario.Rol;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Pruebas unitarias de GRIFO-22 sobre AuthService: sin base de datos ni Spring, con Mockito.
 * Criterios: credenciales válidas, credenciales inválidas y acceso sin permisos (este último
 * también en TokenServiceTest y en PermisosPorRolTest, que recorre la matriz de rutas).
 *
 * Técnica: tabla de decisión para el inicio de sesión (usuario existe × contraseña correcta ×
 * usuario activo); solo la combinación sí-sí-sí entra. En la v2, otra tabla de decisión para la
 * terminal: rol × credencial de terminal → entra con sesión de terminal, entra sin ella o se niega.
 */
class AuthServiceTest {

    private static final String HASH_RELLENO = "hash-de-relleno";
    private static final String HASH_ROSA = "hash-de-rosa";

    private UsuarioRepository usuarios;
    private RolRepository roles;
    private PasswordEncoder passwordEncoder;
    private TokenService tokens;
    private TerminalService terminales;
    private AuthService servicio;
    private Rol dueno;

    @BeforeEach
    void preparar() {
        usuarios = mock(UsuarioRepository.class);
        roles = mock(RolRepository.class);
        passwordEncoder = mock(PasswordEncoder.class);
        tokens = mock(TokenService.class);
        terminales = mock(TerminalService.class);
        when(passwordEncoder.encode("relleno-para-igualar-tiempos")).thenReturn(HASH_RELLENO);
        when(tokens.getDuracion()).thenReturn(Duration.ofHours(8));
        when(tokens.emitir(any())).thenReturn("token-firmado");
        dueno = mock(Rol.class);
        when(dueno.getCodigo()).thenReturn("DUENO");
        servicio = new AuthService(usuarios, roles, passwordEncoder, tokens, terminales);
    }

    // ---------- credenciales válidas ----------

    @Test
    void conCredencialesValidasDevuelveElTokenSuDuracionYElUsuario() {
        conUsuario("rosa.duena", true);
        when(passwordEncoder.matches("clave-correcta", HASH_ROSA)).thenReturn(true);

        TokenResponse respuesta = servicio.iniciarSesion(new LoginRequest("rosa.duena", "clave-correcta"));

        assertThat(respuesta.token()).isEqualTo("token-firmado");
        assertThat(respuesta.tipo()).isEqualTo("Bearer");
        assertThat(respuesta.expiraEnSegundos()).isEqualTo(28_800);
        assertThat(respuesta.usuario().username()).isEqualTo("rosa.duena");
        assertThat(respuesta.usuario().rol()).isEqualTo("DUENO");
    }

    @Test
    void elUsuarioSeBuscaSinEspaciosYEnMinusculas() {
        conUsuario("rosa.duena", true);
        when(passwordEncoder.matches("clave-correcta", HASH_ROSA)).thenReturn(true);

        servicio.iniciarSesion(new LoginRequest("  Rosa.Duena ", "clave-correcta"));

        verify(usuarios).findByUsername("rosa.duena");
    }

    // ---------- credenciales inválidas ----------

    @Test
    void conContrasenaIncorrectaSeRechazaYNoSeEmiteToken() {
        conUsuario("rosa.duena", true);
        when(passwordEncoder.matches("clave-mala", HASH_ROSA)).thenReturn(false);

        assertThatThrownBy(() -> servicio.iniciarSesion(new LoginRequest("rosa.duena", "clave-mala")))
                .isInstanceOf(CredencialesInvalidasException.class);
        verify(tokens, never()).emitir(any());
    }

    @Test
    void unUsuarioInexistenteIgualComparaLaContrasenaParaNoDelatarseConElTiempo() {
        when(usuarios.findByUsername("nadie")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> servicio.iniciarSesion(new LoginRequest("nadie", "cualquiera")))
                .isInstanceOf(CredencialesInvalidasException.class);
        verify(passwordEncoder).matches("cualquiera", HASH_RELLENO);
    }

    @Test
    void elMensajeEsElMismoSiFallaElUsuarioOLaContrasena() {
        conUsuario("rosa.duena", true);
        when(usuarios.findByUsername("nadie")).thenReturn(Optional.empty());

        String porUsuario = mensajeDe(new LoginRequest("nadie", "x"));
        String porContrasena = mensajeDe(new LoginRequest("rosa.duena", "x"));

        assertThat(porUsuario).isEqualTo(porContrasena);
    }

    /** Tabla de decisión del inicio de sesión. */
    @ParameterizedTest(name = "existe={0}, contraseña correcta={1}, activo={2} → {3}")
    @CsvSource({
            "true,  true,  true,  ENTRA",
            "true,  true,  false, RECHAZA",
            "true,  false, true,  RECHAZA",
            "true,  false, false, RECHAZA",
            "false, true,  true,  RECHAZA",
            "false, false, true,  RECHAZA",
    })
    void tablaDeDecisionDelInicioDeSesion(boolean existe, boolean correcta, boolean activo, String esperado) {
        if (existe) {
            conUsuario("rosa.duena", activo);
        } else {
            when(usuarios.findByUsername("rosa.duena")).thenReturn(Optional.empty());
        }
        when(passwordEncoder.matches(eq("clave"), anyString())).thenReturn(correcta);

        LoginRequest solicitud = new LoginRequest("rosa.duena", "clave");

        if (esperado.equals("ENTRA")) {
            assertThat(servicio.iniciarSesion(solicitud).token()).isEqualTo("token-firmado");
        } else {
            assertThatThrownBy(() -> servicio.iniciarSesion(solicitud)).isInstanceOf(CredencialesInvalidasException.class);
        }
    }

    // ---------- terminal (v2) ----------

    /** Tabla de decisión: qué pasa según el rol y la credencial de terminal que envía el panel. */
    @ParameterizedTest(name = "{0} con terminal {1} → {2}")
    @CsvSource({
            "OPERADOR, ninguna,  DENEGADO",
            "OPERADOR, valida,   CON_SESION",
            "OPERADOR, invalida, DENEGADO",
            "ADMIN,    ninguna,  SIN_SESION",
            "ADMIN,    valida,   CON_SESION",
            "ADMIN,    invalida, DENEGADO",
            "DUENO,    ninguna,  SIN_SESION",
            "REPORTES, valida,   SIN_SESION",
    })
    void tablaDeDecisionDeLaTerminal(String rol, String terminal, String esperado) {
        Rol conRol = mock(Rol.class);
        when(conRol.getCodigo()).thenReturn(rol);
        Usuario usuario = new Usuario("ana", null, HASH_ROSA, conRol);
        when(usuarios.findByUsername("ana")).thenReturn(Optional.of(usuario));
        when(passwordEncoder.matches("clave", HASH_ROSA)).thenReturn(true);
        Terminal equipo = new Terminal(new Estacion("E01", "Principal", "Av. Uno 123", "0000"), null, "T1", "Playa 1");
        when(terminales.porCredencial("valida")).thenReturn(Optional.of(equipo));
        when(terminales.porCredencial("invalida")).thenReturn(Optional.empty());
        when(terminales.abrirSesion(usuario, equipo)).thenReturn(new SesionTerminal(usuario, equipo, OffsetDateTime.now()));
        when(tokens.emitir(any(), any())).thenReturn("token-con-sesion");
        LoginRequest solicitud = new LoginRequest("ana", "clave", terminal.equals("ninguna") ? null : terminal);

        switch (esperado) {
            case "DENEGADO" -> {
                assertThatThrownBy(() -> servicio.iniciarSesion(solicitud)).isInstanceOf(AccesoDenegadoException.class);
                verify(terminales, never()).abrirSesion(any(), any());
            }
            case "CON_SESION" -> {
                TokenResponse respuesta = servicio.iniciarSesion(solicitud);
                assertThat(respuesta.token()).isEqualTo("token-con-sesion");
                assertThat(respuesta.terminal().codigo()).isEqualTo("T1");
                assertThat(respuesta.terminal().estacionCodigo()).isEqualTo("E01");
            }
            default -> {
                TokenResponse respuesta = servicio.iniciarSesion(solicitud);
                assertThat(respuesta.token()).isEqualTo("token-firmado");
                assertThat(respuesta.terminal()).isNull();
                verify(terminales, never()).abrirSesion(any(), any());
            }
        }
    }

    // ---------- registro ----------

    @Test
    void alRegistrarLaContrasenaSeGuardaCifradaYElUsuarioEnMinusculas() {
        when(roles.findByCodigo("DUENO")).thenReturn(Optional.of(dueno));
        when(passwordEncoder.encode("clave-segura-123")).thenReturn("$2a$cifrada");
        when(usuarios.save(any())).thenAnswer(invocacion -> invocacion.getArgument(0));

        servicio.registrar(new RegistroRequest(" Luis.Caja ", null, "clave-segura-123", "DUENO"));

        ArgumentCaptor<Usuario> guardado = ArgumentCaptor.forClass(Usuario.class);
        verify(usuarios).save(guardado.capture());
        assertThat(guardado.getValue().getUsername()).isEqualTo("luis.caja");
        assertThat(guardado.getValue().getPasswordHash()).isEqualTo("$2a$cifrada").doesNotContain("clave-segura-123");
    }

    @Test
    void noSeRegistraUnUsuarioNiUnCorreoRepetidos() {
        when(usuarios.existsByUsername("rosa.duena")).thenReturn(true);
        when(usuarios.existsByEmail("rosa@grifo.pe")).thenReturn(true);

        assertThatThrownBy(() -> servicio.registrar(new RegistroRequest("rosa.duena", null, "clave-segura-123", "DUENO")))
                .isInstanceOf(UsuarioDuplicadoException.class);
        assertThatThrownBy(() -> servicio.registrar(new RegistroRequest("otra", "rosa@grifo.pe", "clave-segura-123", "DUENO")))
                .isInstanceOf(UsuarioDuplicadoException.class)
                .hasMessage("Ya existe un usuario con ese correo");
        verify(usuarios, never()).save(any());
    }

    // ---------- utilidades ----------

    private void conUsuario(String username, boolean activo) {
        Usuario usuario = new Usuario(username, null, HASH_ROSA, dueno);
        if (!activo) {
            usuario.desactivar();
        }
        when(usuarios.findByUsername(username)).thenReturn(Optional.of(usuario));
    }

    private String mensajeDe(LoginRequest solicitud) {
        try {
            servicio.iniciarSesion(solicitud);
            return "entró";
        } catch (CredencialesInvalidasException error) {
            return error.getMessage();
        }
    }
}
