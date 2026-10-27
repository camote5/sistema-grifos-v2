package pe.edu.tecsup.grifo.tanque;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.correccion.Correcciones;
import pe.edu.tecsup.grifo.correccion.HistorialConfiguracion;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.isla.Manguera;
import pe.edu.tecsup.grifo.isla.MangueraRepository;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.producto.ProductoRepository;
import pe.edu.tecsup.grifo.tanque.dto.RamalResponse;
import pe.edu.tecsup.grifo.tanque.dto.TanqueDtos.TanqueActualizacion;
import pe.edu.tecsup.grifo.tanque.dto.TanqueDtos.TanqueRequest;
import pe.edu.tecsup.grifo.tanque.dto.TanqueDtos.TanqueResponse;

/** Tanques de combustible (GRIFO-23). */
@Service
public class TanqueService {

    private final TanqueRepository tanques;
    private final ProductoRepository productos;
    private final EstacionService estaciones;
    private final Correcciones correcciones;
    private final HistorialConfiguracion historial;
    private final RamalRepository ramales;
    private final MangueraRepository mangueras;
    private final JdbcTemplate jdbc;

    public TanqueService(TanqueRepository tanques, ProductoRepository productos, EstacionService estaciones,
            Correcciones correcciones, HistorialConfiguracion historial, RamalRepository ramales,
            MangueraRepository mangueras, JdbcTemplate jdbc) {
        this.ramales = ramales;
        this.mangueras = mangueras;
        this.jdbc = jdbc;
        this.estaciones = estaciones;
        this.correcciones = correcciones;
        this.historial = historial;
        this.tanques = tanques;
        this.productos = productos;
    }

    @Transactional(readOnly = true)
    public List<TanqueResponse> listar(boolean soloActivos, Short estacionId) {
        return tanques.findAll().stream()
                .filter(t -> !soloActivos || t.estaActivo())
                .filter(t -> estacionId == null || t.getEstacion().getId().equals(estacionId))
                .sorted(Comparator.comparing((Tanque t) -> t.getEstacion().getCodigo()).thenComparing(Tanque::getCodigo))
                .map(this::respuesta)
                .toList();
    }

    @Transactional(readOnly = true)
    public TanqueResponse buscar(Integer id) {
        return respuesta(obtener(id));
    }

    @Transactional
    public TanqueResponse crear(TanqueRequest solicitud, Integer usuarioId) {
        Estacion estacion = estaciones.activa(solicitud.estacionId());
        String codigo = solicitud.codigo().trim().toUpperCase();
        if (tanques.existsByEstacionIdAndCodigo(estacion.getId(), codigo)) {
            throw new DatoDuplicadoException("La estación " + estacion.getCodigo() + " ya tiene un tanque con el código "
                    + codigo);
        }
        Producto producto = combustible(solicitud.productoId());
        validarNiveles(solicitud.capacidadGal(), solicitud.nivelMinimoGal(), solicitud.nivelCriticoGal(),
                producto.getUnidad());
        Tanque tanque = tanques.save(new Tanque(estacion, codigo, producto, solicitud.capacidadGal(),
                solicitud.nivelMinimoGal(), solicitud.nivelCriticoGal()));
        historial.registrar(usuarioId, TANQUE, tanque.getId(), HistorialConfiguracion.CREAR,
                "Tanque " + codigo + " registrado", null, datos(tanque));
        asegurarRamales(tanque, solicitud.ramales(), usuarioId);
        return respuesta(tanque);
    }

    /** Niveles y estado, siempre. Código, combustible y capacidad solo al corregir (4.11). */
    @Transactional
    public TanqueResponse actualizar(Integer id, TanqueActualizacion cambios, Integer usuarioId) {
        Tanque tanque = obtener(id);
        Map<String, Object> antes = datos(tanque);
        String codigo = cambios.codigo() == null ? tanque.getCodigo() : cambios.codigo().trim().toUpperCase();
        Producto producto = cambios.productoId() == null || cambios.productoId().equals(tanque.getProducto().getId())
                ? tanque.getProducto() : combustible(cambios.productoId());
        BigDecimal capacidad = cambios.capacidadGal() == null ? tanque.getCapacidadGal() : cambios.capacidadGal();
        if (producto != tanque.getProducto() && !ramales.findByTanqueIdOrderByNumero(id).isEmpty()) {
            throw new ReglaDeNegocioException("El tanque " + tanque.getCodigo() + " ya tiene ramales de "
                    + tanque.getProducto().getNombre() + ": no se cambia su combustible");
        }
        if (!cambios.activo() && tanque.estaActivo()) {
            List<Manguera> conectadas = mangueras.findByTanqueIdAndActivoTrueOrderById(id);
            if (!conectadas.isEmpty()) {
                throw new ReglaDeNegocioException("El tanque " + tanque.getCodigo() + " alimenta "
                        + String.join(", ", conectadas.stream().map(Manguera::getCodigo).toList())
                        + ": reasígnalas primero");
            }
        }
        if (!codigo.equals(tanque.getCodigo()) || producto != tanque.getProducto()
                || capacidad.compareTo(tanque.getCapacidadGal()) != 0) {
            correcciones.puedeModificarTanque(id, "El tanque " + tanque.getCodigo(), tanque.getCreadoEn());
            if (!codigo.equals(tanque.getCodigo())
                    && tanques.existsByEstacionIdAndCodigo(tanque.getEstacion().getId(), codigo)) {
                throw new DatoDuplicadoException("La estación " + tanque.getEstacion().getCodigo()
                        + " ya tiene un tanque con el código " + codigo);
            }
            tanque.corregir(codigo, producto, capacidad);
        }
        validarNiveles(tanque.getCapacidadGal(), cambios.nivelMinimoGal(), cambios.nivelCriticoGal(),
                tanque.getProducto().getUnidad());
        tanque.actualizar(cambios.nivelMinimoGal(), cambios.nivelCriticoGal(), cambios.activo());
        historial.registrarSiCambio(usuarioId, TANQUE, id, "Tanque " + codigo + " modificado", antes, datos(tanque));
        if (cambios.ramales() != null) {
            asegurarRamales(tanque, cambios.ramales(), usuarioId);
        }
        return respuesta(tanque);
    }

    /** Retira un ramal libre: queda inactivo y su número no se reutiliza. */
    @Transactional
    public void retirarRamal(Integer tanqueId, Integer ramalId, Integer usuarioId) {
        Ramal ramal = ramales.findById(ramalId).filter(r -> r.getTanque().getId().equals(tanqueId))
                .orElseThrow(() -> new RecursoNoEncontradoException("El tanque " + tanqueId + " no tiene el ramal "
                        + ramalId));
        mangueras.findFirstByRamalIdAndActivoTrue(ramalId).ifPresent(m -> {
            throw new ReglaDeNegocioException("El ramal " + ramal.getCodigo() + " alimenta la manguera "
                    + m.getCodigo() + ": no se retira");
        });
        if (ramal.estaActivo()) {
            Map<String, Object> antes = ramalesActivos(tanqueId);
            ramal.retirar();
            ramales.flush();
            historial.registrar(usuarioId, TANQUE, tanqueId, HistorialConfiguracion.MODIFICAR,
                    "Ramal " + ramal.getCodigo() + " retirado del tanque " + ramal.getTanque().getCodigo(), antes,
                    ramalesActivos(tanqueId));
        }
    }

    /** Ramales de una estación; soloLibres: activos, de tanque activo y sin manguera activa. */
    @Transactional(readOnly = true)
    public List<RamalResponse> listarRamales(Short estacionId, boolean soloLibres) {
        return ramales.findAll().stream()
                .filter(r -> estacionId == null || r.getEstacionId().equals(estacionId))
                .map(r -> RamalResponse.de(r, mangueras.findFirstByRamalIdAndActivoTrue(r.getId()).orElse(null)))
                .filter(r -> !soloLibres || (r.activo() && r.mangueraId() == null
                        && tanques.findById(r.tanqueId()).map(Tanque::estaActivo).orElse(false)))
                .sorted(Comparator.comparing(RamalResponse::productoNombre).thenComparing(RamalResponse::numero))
                .toList();
    }

    /**
     * Deja el tanque con la cantidad de ramales activos indicada; solo sube. Los números nuevos siguen al
     * último del combustible en la estación. El bloqueo por estación y combustible evita que dos altas
     * simultáneas tomen el mismo número.
     */
    private void asegurarRamales(Tanque tanque, int deseados, Integer usuarioId) {
        Producto producto = tanque.getProducto();
        if (producto.getLetraRamal() == null) {
            throw new ReglaDeNegocioException("El combustible " + producto.getNombre() + " no tiene letra de ramal");
        }
        jdbc.queryForList("SELECT pg_advisory_xact_lock(?, ?)", (int) tanque.getEstacion().getId(), producto.getId());
        int activos = jdbc.queryForObject("SELECT count(*) FROM ramal WHERE tanque_id = ? AND activo", Integer.class,
                tanque.getId());
        if (deseados < activos) {
            throw new ReglaDeNegocioException("Para quitar ramales, retira uno libre");
        }
        if (deseados == activos) {
            return;
        }
        int ultimo = jdbc.queryForObject("""
                SELECT coalesce(max(r.numero), 0) FROM ramal r JOIN tanque t ON t.id = r.tanque_id
                WHERE r.estacion_id = ? AND t.producto_id = ?""", Integer.class, tanque.getEstacion().getId(),
                producto.getId());
        Map<String, Object> antes = ramalesActivos(tanque.getId());
        List<String> codigos = new ArrayList<>();
        for (int i = activos; i < deseados; i++) {
            short numero = (short) ++ultimo;
            String codigo = producto.getLetraRamal() + "-R-" + numero;
            ramales.saveAndFlush(new Ramal(tanque, numero, codigo));
            codigos.add(codigo);
        }
        historial.registrar(usuarioId, TANQUE, tanque.getId(), HistorialConfiguracion.MODIFICAR,
                "Ramales " + String.join(", ", codigos) + " agregados al tanque " + tanque.getCodigo(), antes,
                ramalesActivos(tanque.getId()));
    }

    /** Para el historial: los códigos de los ramales activos del tanque. */
    private Map<String, Object> ramalesActivos(Integer tanqueId) {
        return Map.of("ramales", jdbc.queryForList("SELECT codigo FROM ramal WHERE tanque_id = ? AND activo ORDER BY numero",
                String.class, tanqueId));
    }

    private TanqueResponse respuesta(Tanque tanque) {
        return TanqueResponse.de(tanque, ramales.findByTanqueIdOrderByNumero(tanque.getId()).stream()
                .map(r -> RamalResponse.de(r, mangueras.findFirstByRamalIdAndActivoTrue(r.getId()).orElse(null)))
                .toList());
    }

    /** Solo un tanque recién registrado, sin movimientos ni mangueras conectadas (4.11). */
    @Transactional
    public void eliminar(Integer id, Integer usuarioId) {
        Tanque tanque = obtener(id);
        correcciones.puedeEliminarTanque(id, "El tanque " + tanque.getCodigo(), tanque.getCreadoEn());
        historial.registrar(usuarioId, TANQUE, id, HistorialConfiguracion.ELIMINAR,
                "Tanque " + tanque.getCodigo() + " eliminado", datos(tanque), null);
        // Recién registrado y sin mangueras (Correcciones): sus ramales se van con él.
        ramales.deleteAll(ramales.findByTanqueIdOrderByNumero(id));
        tanques.delete(tanque);
    }

    private static final String TANQUE = "TANQUE";

    private static Map<String, Object> datos(Tanque t) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("estacion", t.getEstacion().getCodigo());
        d.put("codigo", t.getCodigo());
        d.put("producto", t.getProducto().getCodigo());
        d.put("capacidadGal", t.getCapacidadGal().toPlainString());
        d.put("nivelMinimoGal", t.getNivelMinimoGal().toPlainString());
        d.put("nivelCriticoGal", t.getNivelCriticoGal().toPlainString());
        d.put("activo", t.estaActivo());
        return d;
    }

    private Producto combustible(Integer productoId) {
        Producto producto = productos.findById(productoId)
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el producto " + productoId));
        if (!"COMBUSTIBLE".equals(producto.getTipo())) {
            throw new ReglaDeNegocioException("Un tanque solo puede guardar combustible; "
                    + producto.getNombre() + " es un producto de tienda");
        }
        return producto;
    }

    /** La misma regla que el CHECK de la base: crítico < mínimo < capacidad, con un mensaje claro. */
    private static void validarNiveles(BigDecimal capacidad, BigDecimal minimo, BigDecimal critico, String unidad) {
        String u = " " + Producto.simbolo(unidad);  // el tanque mide en la unidad de su combustible
        if (critico.compareTo(minimo) >= 0) {
            throw new ReglaDeNegocioException("El nivel crítico (" + texto(critico)
                    + u + ") debe ser menor que el nivel mínimo (" + texto(minimo) + u + ")");
        }
        if (minimo.compareTo(capacidad) >= 0) {
            throw new ReglaDeNegocioException("El nivel mínimo (" + texto(minimo)
                    + u + ") debe ser menor que la capacidad (" + texto(capacidad) + u + ")");
        }
    }

    private Tanque obtener(Integer id) {
        return tanques.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe el tanque " + id));
    }

    private static String texto(BigDecimal numero) {
        return numero.stripTrailingZeros().toPlainString();
    }
}
