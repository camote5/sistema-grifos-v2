package pe.edu.tecsup.grifo.auth;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.auth.dto.LoginRequest;
import pe.edu.tecsup.grifo.auth.dto.RegistroRequest;
import pe.edu.tecsup.grifo.auth.dto.TokenResponse;
import pe.edu.tecsup.grifo.auth.dto.UsuarioResponse;
import pe.edu.tecsup.grifo.comun.AccesoDenegadoException;
import pe.edu.tecsup.grifo.terminal.SesionTerminal;
import pe.edu.tecsup.grifo.terminal.Terminal;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.terminal.dto.TerminalDtos.TerminalDeSesion;
import pe.edu.tecsup.grifo.usuario.Rol;
import pe.edu.tecsup.grifo.usuario.RolRepository;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/** Registro e inicio de sesión (GRIFO-18), con sesión por terminal en la v2 (docs/v2/backend.md, 4.2). */
@Service
public class AuthService {

    private final UsuarioRepository usuarios;
    private final RolRepository roles;
    private final PasswordEncoder passwordEncoder;
    private final TokenService tokens;
    private final TerminalService terminales;

    // Hash de relleno: si el usuario no existe se compara igual contra algo, para que la
    // respuesta tarde lo mismo y no delate qué usuarios existen por el tiempo de respuesta.
    private final String hashDeRelleno;

    public AuthService(UsuarioRepository usuarios, RolRepository roles,
            PasswordEncoder passwordEncoder, TokenService tokens, TerminalService terminales) {
        this.terminales = terminales;
        this.usuarios = usuarios;
        this.roles = roles;
        this.passwordEncoder = passwordEncoder;
        this.tokens = tokens;
        this.hashDeRelleno = passwordEncoder.encode("relleno-para-igualar-tiempos");
    }

    @Transactional
    public TokenResponse iniciarSesion(LoginRequest solicitud) {
        Usuario usuario = usuarios.findByUsername(solicitud.username().trim().toLowerCase()).orElse(null);
        String hash = usuario != null ? usuario.getPasswordHash() : hashDeRelleno;
        boolean coincide = passwordEncoder.matches(solicitud.password(), hash);

        if (usuario == null || !coincide || !usuario.estaActivo()) {
            throw new CredencialesInvalidasException();
        }
        String rol = usuario.getRol().getCodigo();
        boolean conTerminal = solicitud.terminal() != null && !solicitud.terminal().isBlank();
        // La cuenta de servicio de la IA nunca trabaja en una terminal.
        if (!conTerminal || "REPORTES".equals(rol)) {
            if ("OPERADOR".equals(rol)) {
                throw new AccesoDenegadoException("Los operadores inician sesión desde una terminal registrada");
            }
            return TokenResponse.bearer(tokens.emitir(usuario), tokens.getDuracion().toSeconds(),
                    UsuarioResponse.de(usuario), null);
        }
        Terminal terminal = terminales.porCredencial(solicitud.terminal().trim())
                .orElseThrow(() -> new AccesoDenegadoException(
                        "Este equipo no es una terminal activa; pide al administrador que lo active"));
        SesionTerminal sesion = terminales.abrirSesion(usuario, terminal);
        return TokenResponse.bearer(tokens.emitir(usuario, sesion), tokens.getDuracion().toSeconds(),
                UsuarioResponse.de(usuario), TerminalDeSesion.de(sesion));
    }

    @Transactional
    public UsuarioResponse registrar(RegistroRequest solicitud) {
        String username = solicitud.username().trim().toLowerCase();
        if (usuarios.existsByUsername(username)) {
            throw new UsuarioDuplicadoException("Ya existe un usuario con el nombre " + username);
        }
        if (solicitud.email() != null && usuarios.existsByEmail(solicitud.email())) {
            throw new UsuarioDuplicadoException("Ya existe un usuario con ese correo");
        }
        Rol rol = roles.findByCodigo(solicitud.rol())
                .orElseThrow(() -> new IllegalStateException("Rol no encontrado: " + solicitud.rol()));

        Usuario nuevo = new Usuario(username, solicitud.email(),
                passwordEncoder.encode(solicitud.password()), rol);
        return UsuarioResponse.de(usuarios.save(nuevo));
    }

    @Transactional(readOnly = true)
    public UsuarioResponse buscarPorUsername(String username) {
        return usuarios.findByUsername(username).map(UsuarioResponse::de)
                .orElseThrow(CredencialesInvalidasException::new);
    }
}
