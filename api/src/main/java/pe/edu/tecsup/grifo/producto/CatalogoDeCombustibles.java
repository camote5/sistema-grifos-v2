package pe.edu.tecsup.grifo.producto;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.CampoObligatorioException;
import pe.edu.tecsup.grifo.comun.DatoDuplicadoException;
import pe.edu.tecsup.grifo.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.producto.dto.CombustibleResponse;

/**
 * El catálogo oficial de combustibles (V30): un combustible solo se habilita desde aquí, con el código, el nombre, la
 * unidad y la letra de ramal del catálogo; o se enlaza a él si ya existía sin clave.
 */
@Service
public class CatalogoDeCombustibles {

    private static final String ELEGIR = "Elige el combustible del catálogo";

    private final CombustibleRepository combustibles;
    private final ProductoRepository productos;

    public CatalogoDeCombustibles(CombustibleRepository combustibles, ProductoRepository productos) {
        this.combustibles = combustibles;
        this.productos = productos;
    }

    /** Los combustibles del catálogo en su orden, con el producto que ya los habilita, si lo hay. */
    @Transactional(readOnly = true)
    public List<CombustibleResponse> listar() {
        Map<String, Integer> habilitados = productos.findAll().stream()
                .filter(p -> p.getCombustibleClave() != null)
                .collect(Collectors.toMap(Producto::getCombustibleClave, Producto::getId));
        return combustibles.findAllByOrderByOrden().stream()
                .map(c -> CombustibleResponse.de(c, habilitados.get(c.getClave()))).toList();
    }

    /** Crea el producto del combustible con los datos del catálogo. Nada se guarda si algo choca. */
    @Transactional
    public Producto habilitar(String clave) {
        Combustible combustible = obtener(clave);
        exigirLibre(combustible);
        productos.findByCodigo(combustible.getCodigo()).ifPresent(otro -> {
            throw new DatoDuplicadoException("El código " + combustible.getCodigo() + " del catálogo ya lo usa "
                    + otro.getNombre());
        });
        productos.findByTipoAndLetraRamal("COMBUSTIBLE", combustible.getLetraRamal()).ifPresent(otro -> {
            throw new DatoDuplicadoException("La letra " + combustible.getLetraRamal() + " ya es de los ramales de "
                    + otro.getNombre());
        });
        Producto producto = new Producto(combustible.getCodigo(), combustible.getNombre(), "COMBUSTIBLE",
                combustible.getUnidad());
        producto.asignarLetraRamal(combustible.getLetraRamal());
        producto.enlazarCombustible(combustible);
        return productos.save(producto);
    }

    /** Enlaza un combustible sin clave: toma el nombre oficial y conserva su código y su letra de ramal. */
    @Transactional
    public void enlazar(Producto producto, String clave) {
        Combustible combustible = obtener(clave);
        exigirLibre(combustible);
        if (!combustible.getUnidad().equals(producto.getUnidad())) {
            throw new ReglaDeNegocioException("La unidad de " + producto.getNombre() + " no coincide con la de "
                    + combustible.getNombre());
        }
        producto.enlazarCombustible(combustible);
    }

    /** Nombre corto de la clave dada; null si no hay clave o no existe. */
    @Transactional(readOnly = true)
    public String nombreCorto(String clave) {
        return clave == null ? null : combustibles.findById(clave).map(Combustible::getNombreCorto).orElse(null);
    }

    /** Nombre corto de cada clave del catálogo, para listar sin una consulta por producto. */
    @Transactional(readOnly = true)
    public Map<String, String> nombresCortos() {
        return combustibles.findAll().stream().collect(Collectors.toMap(Combustible::getClave,
                Combustible::getNombreCorto, (a, b) -> a, LinkedHashMap::new));
    }

    private Combustible obtener(String clave) {
        if (clave == null || clave.isBlank()) {
            throw new CampoObligatorioException("combustible", ELEGIR);
        }
        return combustibles.findById(clave.trim()).orElseThrow(() -> new CampoObligatorioException("combustible", ELEGIR));
    }

    private void exigirLibre(Combustible combustible) {
        if (productos.findByCombustibleClave(combustible.getClave()).isPresent()) {
            throw new DatoDuplicadoException(combustible.getNombre() + " ya está habilitado");
        }
    }
}
