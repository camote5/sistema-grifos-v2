package pe.edu.tecsup.grifo.tanque;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.correccion.Correcciones;
import pe.edu.tecsup.grifo.correccion.HistorialConfiguracion;
import pe.edu.tecsup.grifo.estacion.Estacion;
import pe.edu.tecsup.grifo.estacion.EstacionService;
import pe.edu.tecsup.grifo.producto.Producto;
import pe.edu.tecsup.grifo.producto.ProductoRepository;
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

    public TanqueService(TanqueRepository tanques, ProductoRepository productos, EstacionService estaciones,
            Correcciones correcciones, HistorialConfiguracion historial) {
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
                .map(TanqueResponse::de)
                .toList();
    }

    @Transactional(readOnly = true)
    public TanqueResponse buscar(Integer id) {
        return TanqueResponse.de(obtener(id));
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
        return TanqueResponse.de(tanque);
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
        return TanqueResponse.de(tanque);
    }

    /** Solo un tanque recién registrado, sin movimientos ni mangueras conectadas (4.11). */
    @Transactional
    public void eliminar(Integer id, Integer usuarioId) {
        Tanque tanque = obtener(id);
        correcciones.puedeEliminarTanque(id, "El tanque " + tanque.getCodigo(), tanque.getCreadoEn());
        historial.registrar(usuarioId, TANQUE, id, HistorialConfiguracion.ELIMINAR,
                "Tanque " + tanque.getCodigo() + " eliminado", datos(tanque), null);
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
