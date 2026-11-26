package pe.edu.tecsup.grifo.usuario;

import pe.edu.tecsup.grifo.central.DuenoDelCentro;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.auth.SesionesDeNavegador;
import pe.edu.tecsup.grifo.auth.UsuarioDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.terminal.SesionTerminalRepository;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.trabajador.Trabajador;
import pe.edu.tecsup.grifo.trabajador.TrabajadorRepository;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.SesionActual;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.UsuarioActualizacion;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.UsuarioDetalle;
import pe.edu.tecsup.grifo.usuario.dto.UsuarioDtos.UsuarioRequest;

/**
 * Cuentas de acceso (v2). Reglas:
 * - Un OPERADOR va vinculado a un trabajador activo, que no tenga otra cuenta.
 * - La cuenta de servicio REPORTES no se vincula a ninguna persona.
 * - El administrador no se desactiva ni se quita el rol a sí mismo, y siempre queda uno activo.
 * - Desactivar una cuenta la saca de la terminal donde esté; su token deja de valer.
 * - Solo un OPERADOR tiene PIN, y no puede ser obvio (todos iguales o seguidos).
 */
@Service
public class UsuarioService {

    private final UsuarioRepository usuarios;
    private final RolRepository roles;
    private final TrabajadorRepository trabajadores;
    private final PasswordEncoder passwordEncoder;
    private final TerminalService terminales;
    private final SesionTerminalRepository sesiones;
    private final SesionesDeNavegador renovaciones;

    public UsuarioService(UsuarioRepository usuarios, RolRepository roles, TrabajadorRepository trabajadores,
            PasswordEncoder passwordEncoder, TerminalService terminales, SesionTerminalRepository sesiones,
            SesionesDeNavegador renovaciones) {
        this.usuarios = usuarios;
        this.roles = roles;
        this.trabajadores = trabajadores;
        this.passwordEncoder = passwordEncoder;
        this.terminales = terminales;
        this.sesiones = sesiones;
        this.renovaciones = renovaciones;
    }

    /** Filtros opcionales: rol y texto en el usuario o el nombre del trabajador. */
    @Transactional(readOnly = true)
    public List<UsuarioDetalle> listar(String rol, String q) {
        String filtro = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        return usuarios.findAll().stream()
                .filter(u -> !AdministradorInicial.CUENTA_DE_PRECIOS.equals(u.getUsername()))   // cuenta técnica (V29)
                .filter(u -> !DuenoDelCentro.esEspejo(u.getUsername()))   // cuentas espejo del dueño (4.20)
                .filter(u -> rol == null || u.getRol().getCodigo().equals(rol))
                .map(this::detalle)
                .filter(d -> filtro.isEmpty() || d.username().contains(filtro)
                        || (d.trabajador() != null && d.trabajador().toLowerCase(Locale.ROOT).contains(filtro)))
                .sorted(Comparator.comparing(UsuarioDetalle::username))
                .toList();
    }

    @Transactional(readOnly = true)
    public UsuarioDetalle buscar(Integer id) {
        return detalle(obtener(id));
    }

    @Transactional
    public UsuarioDetalle crear(UsuarioRequest datos) {
        String username = datos.username().trim().toLowerCase(Locale.ROOT);
        if (usuarios.existsByUsername(username)) {
            throw new UsuarioDuplicadoException("Ya existe un usuario con el nombre " + username);
        }
        String email = vacioANulo(datos.email());
        if (email != null && usuarios.existsByEmail(email)) {
            throw new UsuarioDuplicadoException("Ya existe un usuario con ese correo");
        }
        Rol rol = rol(datos.rol());
        Integer trabajadorId = validarTrabajador(rol, datos.trabajadorId(), null);
        Usuario nuevo = usuarios.save(new Usuario(username, email, passwordEncoder.encode(datos.password()), rol,
                trabajadorId));
        return detalle(nuevo);
    }

    @Transactional
    public UsuarioDetalle actualizar(Integer id, UsuarioActualizacion cambios, Sesion quien) {
        Usuario usuario = obtener(id);
        Rol rol = rol(cambios.rol());
        boolean esAdmin = "ADMIN".equals(usuario.getRol().getCodigo()) && usuario.estaActivo();
        boolean dejaDeSerAdmin = esAdmin && (!"ADMIN".equals(rol.getCodigo()) || !cambios.activo());
        if (id.equals(quien.usuarioId()) && dejaDeSerAdmin) {
            throw new ReglaDeNegocioException("No puedes desactivarte ni quitarte el rol de administrador");
        }
        if (dejaDeSerAdmin && usuarios.contarAdministradoresActivos() <= 1) {
            throw new ReglaDeNegocioException("Debe quedar al menos un administrador activo");
        }
        String email = vacioANulo(cambios.email());
        if (email != null && usuarios.existsByEmailAndIdNot(email, id)) {
            throw new UsuarioDuplicadoException("Ya existe un usuario con ese correo");
        }
        Integer trabajadorId = validarTrabajador(rol, cambios.trabajadorId(), id);
        usuario.actualizar(email, rol, trabajadorId, cambios.activo());
        if (!cambios.activo()) {
            terminales.cerrarSesionesDe(id);
            renovaciones.revocarDeUsuario(id);
        }
        return detalle(usuario);
    }

    /** El administrador le pone una contraseña nueva (por ejemplo, si la olvidó). */
    @Transactional
    public void restablecerClave(Integer id, String password) {
        obtener(id).cambiarClave(passwordEncoder.encode(password));
        renovaciones.revocarDeUsuario(id);
    }

    /** El administrador asigna el PIN con que el operador entra a una terminal activada. */
    @Transactional
    public void asignarPin(Integer id, String pin) {
        Usuario usuario = obtener(id);
        if (!"OPERADOR".equals(usuario.getRol().getCodigo())) {
            throw new ReglaDeNegocioException("Solo los operadores entran con PIN");
        }
        if (esObvio(pin)) {
            throw new ReglaDeNegocioException("El PIN no puede tener todos los dígitos iguales ni seguidos");
        }
        usuario.cambiarPin(passwordEncoder.encode(pin));
    }

    /** Cada uno cambia su propia contraseña, sabiendo la actual. */
    @Transactional
    public void cambiarMiClave(Sesion quien, String actual, String nueva) {
        Usuario usuario = obtener(quien.usuarioId());
        if (!passwordEncoder.matches(actual, usuario.getPasswordHash())) {
            throw new ReglaDeNegocioException("La contraseña actual no es correcta");
        }
        if (actual.equals(nueva)) {
            throw new ReglaDeNegocioException("La contraseña nueva debe ser distinta de la actual");
        }
        usuario.cambiarClave(passwordEncoder.encode(nueva));
        renovaciones.revocarDeUsuario(usuario.getId());
    }

    // ---------- reglas ----------

    /** Devuelve el trabajador a vincular (o null) después de validar las reglas del rol. */
    private Integer validarTrabajador(Rol rol, Integer trabajadorId, Integer usuarioId) {
        if ("REPORTES".equals(rol.getCodigo())) {
            if (trabajadorId != null) {
                throw new ReglaDeNegocioException("La cuenta de servicio no se vincula a un trabajador");
            }
            return null;
        }
        if (trabajadorId == null) {
            if ("OPERADOR".equals(rol.getCodigo())) {
                throw new ReglaDeNegocioException("Un operador debe estar vinculado a un trabajador");
            }
            return null;
        }
        Trabajador trabajador = trabajadores.findById(trabajadorId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el trabajador " + trabajadorId));
        if (!trabajador.estaActivo()) {
            throw new ReglaDeNegocioException("El trabajador " + trabajador.nombreCompleto() + " está inactivo");
        }
        usuarios.findByTrabajadorId(trabajadorId)
                .filter(otro -> !otro.getId().equals(usuarioId))
                .ifPresent(otro -> {
                    throw new UsuarioDuplicadoException("El trabajador " + trabajador.nombreCompleto()
                            + " ya tiene la cuenta " + otro.getUsername());
                });
        return trabajadorId;
    }

    /** 1111, 1234 o 4321: lo primero que probaría alguien en la terminal. */
    private static boolean esObvio(String pin) {
        boolean iguales = true;
        boolean suben = true;
        boolean bajan = true;
        for (int i = 1; i < pin.length(); i++) {
            int paso = pin.charAt(i) - pin.charAt(i - 1);
            iguales &= paso == 0;
            suben &= paso == 1;
            bajan &= paso == -1;
        }
        return iguales || suben || bajan;
    }

    private UsuarioDetalle detalle(Usuario u) {
        String trabajador = u.getTrabajadorId() == null ? null
                : trabajadores.findById(u.getTrabajadorId()).map(Trabajador::nombreCompleto).orElse(null);
        SesionActual sesion = sesiones.abiertaParaLeer(u.getId())
                .map(s -> new SesionActual(s.getId(), s.getTerminal().getId(), s.getTerminal().getCodigo(),
                        Fechas.enPeru(s.getInicio())))
                .orElse(null);
        return new UsuarioDetalle(u.getId(), u.getUsername(), u.getEmail(), u.getRol().getCodigo(), u.estaActivo(),
                u.getTrabajadorId(), trabajador, Fechas.enPeru(u.getCreadoEn()), sesion, u.tienePin());
    }

    private Rol rol(String codigo) {
        return roles.findByCodigo(codigo)
                .orElseThrow(() -> new IllegalStateException("Rol no encontrado: " + codigo));
    }

    private Usuario obtener(Integer id) {
        // La cuenta técnica de ms-precios (V29) no se ve ni se cambia desde aquí: si se renombrara, los precios se congelarían.
        // Tampoco las cuentas espejo del dueño del centro (4.20): con su clave, alguien de la sede actuaría a su nombre.
        return usuarios.findById(id).filter(u -> !AdministradorInicial.CUENTA_DE_PRECIOS.equals(u.getUsername()))
                .filter(u -> !DuenoDelCentro.esEspejo(u.getUsername()))
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el usuario " + id));
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }
}
