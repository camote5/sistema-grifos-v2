package pe.edu.tecsup.grifo.trabajador;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.correccion.HistorialConfiguracion;
import pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.AnulacionRequest;
import pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.ContratoRequest;
import pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.ContratoResponse;
import pe.edu.tecsup.grifo.trabajador.dto.ContratoDtos.TerminoRequest;
import pe.edu.tecsup.grifo.usuario.UsuarioRepository;

/**
 * Contratos del personal (docs/v2/backend.md 4.24): sucesivos, sin cruzarse; la planilla sale del tipo; la fecha de
 * ingreso del trabajador es el inicio de su primer contrato. Todo cambio queda en el historial (entidad CONTRATO).
 */
@Service
public class ContratoService {

    static final String ENTIDAD = "CONTRATO";
    private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final ContratoRepository contratos;
    private final TrabajadorRepository trabajadores;
    private final UsuarioRepository usuarios;
    private final HistorialConfiguracion historial;
    private final JdbcTemplate jdbc;

    public ContratoService(ContratoRepository contratos, TrabajadorRepository trabajadores, UsuarioRepository usuarios,
            HistorialConfiguracion historial, JdbcTemplate jdbc) {
        this.contratos = contratos;
        this.trabajadores = trabajadores;
        this.usuarios = usuarios;
        this.historial = historial;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public List<ContratoResponse> listar(Integer trabajadorId) {
        obtener(trabajadorId);
        return contratos.deTrabajador(trabajadorId).stream().map(ContratoResponse::de).toList();
    }

    /** Los contratos que cuentan (no anulados), del más reciente al más antiguo: para el historial laboral. */
    @Transactional(readOnly = true)
    public List<Contrato> de(Integer trabajadorId) {
        return contratos.deTrabajador(trabajadorId).stream().filter(c -> !c.estaAnulado()).toList();
    }

    /** El contrato que rige hoy de cada trabajador indicado (los que no tienen, no aparecen). */
    @Transactional(readOnly = true)
    public Map<Integer, ContratoResponse> vigentes(Collection<Integer> trabajadoresIds) {
        LocalDate hoy = LocalDate.now(Fechas.ZONA);
        Map<Integer, ContratoResponse> vigentes = new LinkedHashMap<>();
        if (trabajadoresIds.isEmpty()) {
            return vigentes;
        }
        for (Contrato c : contratos.deTrabajadores(trabajadoresIds)) {
            if ("VIGENTE".equals(c.estadoEn(hoy))) {
                vigentes.putIfAbsent(c.getTrabajador().getId(), ContratoResponse.de(c));
            }
        }
        return vigentes;
    }

    @Transactional
    public ContratoResponse registrar(Integer trabajadorId, ContratoRequest datos, Integer usuarioId) {
        // Uno a la vez por trabajador: dos registros simultáneos no deben cruzarse.
        jdbc.queryForList("SELECT id FROM trabajador WHERE id = ? FOR UPDATE", trabajadorId);
        Trabajador trabajador = obtener(trabajadorId);
        validar(datos.tipo(), datos.fechaInicio(), datos.fechaFin());
        List<Contrato> existentes = contratos.deTrabajador(trabajadorId).stream().filter(c -> !c.estaAnulado()).toList();
        for (Contrato c : existentes) {
            if (c.seCruzaCon(datos.fechaInicio(), datos.fechaFin())) {
                throw new DatoDuplicadoException("Se cruza con el contrato del " + c.getFechaInicio().format(DIA)
                        + (c.finEfectivo() == null ? " sin fecha de fin" : " al " + c.finEfectivo().format(DIA)));
            }
        }
        if (Contrato.PLAZO_FIJO.equals(datos.tipo())) {
            validarTopeDeLaCadena(existentes, datos.fechaInicio(), datos.fechaFin());
        }
        Contrato contrato = contratos.saveAndFlush(new Contrato(trabajador, datos.tipo(), datos.cargo().trim(),
                datos.fechaInicio(), datos.fechaFin(), vacioANulo(datos.observacion()),
                usuarios.getReferenceById(usuarioId)));
        historial.registrar(usuarioId, ENTIDAD, contrato.getId(), HistorialConfiguracion.CREAR,
                "Contrato " + datos.tipo() + " de " + trabajador.nombreCompleto() + " registrado", null, datos(contrato));
        // La fecha de ingreso solo se adelanta: un contrato registrado hoy no borra los años que ya trabajó.
        LocalDate ingreso = trabajador.getFechaIngreso();
        if (datos.fechaInicio().isBefore(ingreso)) {
            trabajador.ingresarDesde(datos.fechaInicio());
            historial.registrar(usuarioId, ENTIDAD, contrato.getId(), HistorialConfiguracion.MODIFICAR,
                    "Fecha de ingreso de " + trabajador.nombreCompleto() + " adelantada del " + ingreso.format(DIA) + " al "
                            + datos.fechaInicio().format(DIA), Map.of("fechaIngreso", String.valueOf(ingreso)),
                    Map.of("fechaIngreso", String.valueOf(datos.fechaInicio())));
        }
        return ContratoResponse.de(contratos.findById(contrato.getId()).orElseThrow());
    }

    @Transactional
    public ContratoResponse anular(Integer trabajadorId, Integer contratoId, AnulacionRequest datos, Integer usuarioId) {
        Contrato contrato = bloquear(trabajadorId, contratoId);
        if (contrato.estaAnulado()) {
            throw new ReglaDeNegocioException("El contrato ya está anulado");
        }
        Map<String, Object> antes = datos(contrato);
        contrato.anular(datos.motivo().trim(), usuarios.getReferenceById(usuarioId), Fechas.ahora());
        historial.registrar(usuarioId, ENTIDAD, contrato.getId(), HistorialConfiguracion.MODIFICAR,
                "Contrato de " + contrato.getTrabajador().nombreCompleto() + " anulado: " + datos.motivo().trim(), antes,
                datos(contrato));
        return ContratoResponse.de(contrato);
    }

    @Transactional
    public ContratoResponse terminar(Integer trabajadorId, Integer contratoId, TerminoRequest datos, Integer usuarioId) {
        Contrato contrato = bloquear(trabajadorId, contratoId);
        if (contrato.estaAnulado()) {
            throw new ReglaDeNegocioException("El contrato está anulado");
        }
        if (contrato.getTermino() != null) {
            throw new ReglaDeNegocioException("El contrato ya se terminó");
        }
        if (datos.fecha().isBefore(contrato.getFechaInicio())
                || (contrato.getFechaFin() != null && datos.fecha().isAfter(contrato.getFechaFin()))) {
            throw new ReglaDeNegocioException("El término debe caer dentro del contrato");
        }
        Map<String, Object> antes = datos(contrato);
        contrato.terminar(datos.fecha(), datos.motivo().trim());
        historial.registrar(usuarioId, ENTIDAD, contrato.getId(), HistorialConfiguracion.MODIFICAR,
                "Contrato de " + contrato.getTrabajador().nombreCompleto() + " terminado: " + datos.motivo().trim(), antes,
                datos(contrato));
        return ContratoResponse.de(contrato);
    }

    /** El contrato del trabajador, bloqueado: dos términos o anulaciones simultáneos se atienden uno tras otro. */
    private Contrato bloquear(Integer trabajadorId, Integer contratoId) {
        jdbc.queryForList("SELECT id FROM contrato_trabajador WHERE id = ? FOR UPDATE", contratoId);
        return contratos.findById(contratoId)
                .filter(c -> c.getTrabajador().getId().equals(trabajadorId))
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el contrato " + contratoId));
    }

    /**
     * Art. 74 del D. Leg. 728: los contratos sujetos a modalidad seguidos con el mismo empleador no pasan de 5 años en
     * total; pasado ese tope el contrato es de plazo indeterminado. Se suman los plazos fijos contiguos (uno empieza el
     * día siguiente al fin del otro) antes y después del nuevo.
     */
    static void validarTopeDeLaCadena(List<Contrato> existentes, LocalDate inicio, LocalDate fin) {
        List<Contrato> fijos = existentes.stream().filter(c -> Contrato.PLAZO_FIJO.equals(c.getTipo())
                && c.finEfectivo() != null).toList();
        LocalDate desde = inicio;
        for (var previo = anteriorA(fijos, desde); previo.isPresent(); previo = anteriorA(fijos, desde)) {
            desde = previo.get().getFechaInicio();
        }
        LocalDate hasta = fin;
        for (var siguiente = siguienteA(fijos, hasta); siguiente.isPresent(); siguiente = siguienteA(fijos, hasta)) {
            hasta = siguiente.get().finEfectivo();
        }
        if (!hasta.isBefore(desde.plusYears(5))) {
            throw new ReglaDeNegocioException("Los contratos de plazo fijo seguidos sumarían más de 5 años: pasado ese "
                    + "tope el contrato es de plazo indeterminado (art. 74 del D. Leg. 728)");
        }
    }

    private static Optional<Contrato> anteriorA(List<Contrato> fijos, LocalDate inicio) {
        return fijos.stream().filter(c -> c.finEfectivo().plusDays(1).equals(inicio)).findFirst();
    }

    private static Optional<Contrato> siguienteA(List<Contrato> fijos, LocalDate fin) {
        return fijos.stream().filter(c -> c.getFechaInicio().equals(fin.plusDays(1))).findFirst();
    }

    /** Las reglas de cada tipo (4.24). */
    static void validar(String tipo, LocalDate inicio, LocalDate fin) {
        if (Contrato.INDETERMINADO.equals(tipo) && fin != null) {
            throw new ReglaDeNegocioException("Un contrato de plazo indeterminado no lleva fecha de fin");
        }
        if (fin == null && !Contrato.INDETERMINADO.equals(tipo) && !Contrato.TIEMPO_PARCIAL.equals(tipo)) {
            throw new ReglaDeNegocioException("Indica la fecha de fin del contrato");
        }
        if (fin != null && fin.isBefore(inicio)) {
            throw new ReglaDeNegocioException("La fecha de fin no puede ser anterior a la de inicio");
        }
        if (Contrato.PLAZO_FIJO.equals(tipo) && !fin.isBefore(inicio.plusYears(5))) {
            throw new ReglaDeNegocioException("Un contrato de plazo fijo dura hasta 5 años");
        }
    }

    private Trabajador obtener(Integer id) {
        return trabajadores.findById(id)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el trabajador " + id));
    }

    private static Map<String, Object> datos(Contrato c) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("tipo", c.getTipo());
        d.put("cargo", c.getCargo());
        d.put("fechaInicio", String.valueOf(c.getFechaInicio()));
        d.put("fechaFin", Optional.ofNullable(c.getFechaFin()).map(String::valueOf).orElse(null));
        d.put("termino", Optional.ofNullable(c.getTermino()).map(String::valueOf).orElse(null));
        d.put("motivoTermino", c.getMotivoTermino());
        d.put("motivoAnulacion", c.getMotivoAnulacion());
        return d;
    }

    private static String vacioANulo(String texto) {
        return texto == null || texto.isBlank() ? null : texto.trim();
    }
}
