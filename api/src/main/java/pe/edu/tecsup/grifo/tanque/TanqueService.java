package pe.edu.tecsup.grifo.tanque;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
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

    public TanqueService(TanqueRepository tanques, ProductoRepository productos, EstacionService estaciones) {
        this.estaciones = estaciones;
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
    public TanqueResponse crear(TanqueRequest solicitud) {
        Estacion estacion = estaciones.activa(solicitud.estacionId());
        String codigo = solicitud.codigo().trim().toUpperCase();
        if (tanques.existsByEstacionIdAndCodigo(estacion.getId(), codigo)) {
            throw new DatoDuplicadoException("La estación " + estacion.getCodigo() + " ya tiene un tanque con el código "
                    + codigo);
        }
        Producto producto = productos.findById(solicitud.productoId())
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe el producto " + solicitud.productoId()));
        if (!"COMBUSTIBLE".equals(producto.getTipo())) {
            throw new ReglaDeNegocioException("Un tanque solo puede guardar combustible; "
                    + producto.getNombre() + " es un producto de tienda");
        }
        validarNiveles(solicitud.capacidadGal(), solicitud.nivelMinimoGal(), solicitud.nivelCriticoGal());
        return TanqueResponse.de(tanques.save(new Tanque(estacion, codigo, producto, solicitud.capacidadGal(),
                solicitud.nivelMinimoGal(), solicitud.nivelCriticoGal())));
    }

    @Transactional
    public TanqueResponse actualizar(Integer id, TanqueActualizacion cambios) {
        Tanque tanque = obtener(id);
        validarNiveles(tanque.getCapacidadGal(), cambios.nivelMinimoGal(), cambios.nivelCriticoGal());
        tanque.actualizar(cambios.nivelMinimoGal(), cambios.nivelCriticoGal(), cambios.activo());
        return TanqueResponse.de(tanque);
    }

    /** La misma regla que el CHECK de la base: crítico < mínimo < capacidad, con un mensaje claro. */
    private static void validarNiveles(BigDecimal capacidad, BigDecimal minimo, BigDecimal critico) {
        if (critico.compareTo(minimo) >= 0) {
            throw new ReglaDeNegocioException("El nivel crítico (" + texto(critico)
                    + " gal) debe ser menor que el nivel mínimo (" + texto(minimo) + " gal)");
        }
        if (minimo.compareTo(capacidad) >= 0) {
            throw new ReglaDeNegocioException("El nivel mínimo (" + texto(minimo)
                    + " gal) debe ser menor que la capacidad (" + texto(capacidad) + " gal)");
        }
    }

    private Tanque obtener(Integer id) {
        return tanques.findById(id).orElseThrow(() -> new RecursoNoEncontradoException("No existe el tanque " + id));
    }

    private static String texto(BigDecimal numero) {
        return numero.stripTrailingZeros().toPlainString();
    }
}
