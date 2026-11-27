package pe.edu.tecsup.grifo.trabajador;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.terminal.TerminalService;
import pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.ContratoResponse;
import pe.edu.tecsup.grifo.trabajador.dto.TrabajadorDtos.TrabajadorActualizacion;
import pe.edu.tecsup.grifo.trabajador.dto.TrabajadorDtos.TrabajadorRequest;
import pe.edu.tecsup.grifo.trabajador.dto.TrabajadorDtos.TrabajadorResponse;
import pe.edu.tecsup.grifo.usuario.Usuario;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Trabajadores del grifo (v2). Dar de baja a un trabajador desactiva también su cuenta y lo saca
 * de la terminal: quien ya no trabaja no puede seguir vendiendo.
 */
@Service
public class TrabajadorService {

    private final TrabajadorRepository trabajadores;
    private final UsuarioRepository usuarios;
    private final TerminalService terminales;
    private final ContratoService contratos;

    public TrabajadorService(TrabajadorRepository trabajadores, UsuarioRepository usuarios,
            TerminalService terminales, ContratoService contratos) {
        this.contratos = contratos;
        this.trabajadores = trabajadores;
        this.usuarios = usuarios;
        this.terminales = terminales;
    }

    /** Busca por DNI o nombre (q opcional). */
    @Transactional(readOnly = true)
    public List<TrabajadorResponse> listar(String q, boolean soloActivos) {
        String filtro = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        List<Trabajador> lista = trabajadores.findAll().stream()
                .filter(t -> !soloActivos || t.estaActivo())
                .filter(t -> filtro.isEmpty() || t.getDni().startsWith(filtro)
                        || t.nombreCompleto().toLowerCase(Locale.ROOT).contains(filtro))
                .sorted(Comparator.comparing(Trabajador::getApellidos).thenComparing(Trabajador::getNombres))
                .toList();
        Map<Integer, ContratoResponse> vigentes = contratos.vigentes(lista.stream().map(Trabajador::getId).toList());
        return lista.stream()
                .map(t -> TrabajadorResponse.de(t, usuarios.findByTrabajadorId(t.getId()).orElse(null),
                        vigentes.get(t.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public TrabajadorResponse buscar(Integer id) {
        return respuesta(obtener(id));
    }

    @Transactional
    public TrabajadorResponse crear(TrabajadorRequest datos) {
        if (trabajadores.existsByDni(datos.dni())) {
            throw new DatoDuplicadoException("Ya existe un trabajador con el DNI " + datos.dni());
        }
        LocalDate ingreso = datos.fechaIngreso() != null ? datos.fechaIngreso() : LocalDate.now(Fechas.ZONA);
        return respuesta(trabajadores.save(new Trabajador(datos.dni(), datos.nombres().trim(),
                datos.apellidos().trim(), vacioANulo(datos.telefono()), ingreso)));
    }

    @Transactional
    public TrabajadorResponse actualizar(Integer id, TrabajadorActualizacion cambios) {
        Trabajador trabajador = obtener(id);
        trabajador.actualizar(cambios.nombres().trim(), cambios.apellidos().trim(), vacioANulo(cambios.telefono()),
                cambios.activo());
        if (!cambios.activo()) {
            usuarios.findByTrabajadorId(id).ifPresent(usuario -> {
                usuario.desactivar();
                terminales.cerrarSesionesDe(usuario.getId());
            });
        }
        return respuesta(trabajador);
    }

    private TrabajadorResponse respuesta(Trabajador trabajador) {
        Usuario cuenta = usuarios.findByTrabajadorId(trabajador.getId()).orElse(null);
        return TrabajadorResponse.de(trabajador, cuenta,
                contratos.vigentes(List.of(trabajador.getId())).get(trabajador.getId()));
    }

    private Trabajador obtener(Integer id) {
        return trabajadores.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el trabajador " + id));
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }
}
