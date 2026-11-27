package pe.edu.tecsup.grifo.producto;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.producto.dto.PrecioRequest;
import pe.edu.tecsup.grifo.producto.dto.PrecioPorEstacionResponse;
import pe.edu.tecsup.grifo.producto.dto.PrecioResponse;
import pe.edu.tecsup.grifo.producto.dto.ProductoActualizacion;
import pe.edu.tecsup.grifo.producto.dto.ProductoRequest;
import pe.edu.tecsup.grifo.producto.dto.ProductoResponse;

/**
 * Productos y precios (GRIFO-24). Consultar: cualquier rol. Crear, editar y cambiar precios:
 * solo ADMIN. Los permisos están en SeguridadConfig, bajo /api/v1/productos.
 */
@RestController
@RequestMapping("/api/v1/productos")
public class ProductoController {

    private final ProductoService servicio;

    public ProductoController(ProductoService servicio) {
        this.servicio = servicio;
    }

    /** Lista con el precio vigente. Filtros opcionales: ?tipo=COMBUSTIBLE y ?soloActivos=true. */
    @GetMapping
    public List<ProductoResponse> listar(@RequestParam(required = false) String tipo,
            @RequestParam(defaultValue = "false") boolean soloActivos) {
        return servicio.listar(tipo, soloActivos);
    }

    @GetMapping("/{id}")
    public ProductoResponse buscar(@PathVariable Integer id) {
        return servicio.buscar(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductoResponse crear(@Valid @RequestBody ProductoRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        return servicio.crear(solicitud, usuarioId(token));
    }

    @PutMapping("/{id}")
    public ProductoResponse actualizar(@PathVariable Integer id,
            @Valid @RequestBody ProductoActualizacion cambios, @AuthenticationPrincipal Jwt token) {
        return servicio.actualizar(id, cambios, usuarioId(token));
    }

    /** Corregir un error de registro: plazo de 1 hora y sin movimientos (docs/v2/backend.md, 4.11). */
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void eliminar(@PathVariable Integer id, @AuthenticationPrincipal Jwt token) {
        servicio.eliminar(id, usuarioId(token));
    }

    /** Cierra el precio vigente y registra el nuevo. */
    @PutMapping("/{id}/precio")
    public ProductoResponse cambiarPrecio(@PathVariable Integer id, @Valid @RequestBody PrecioRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        return servicio.cambiarPrecio(id, solicitud.precio(), usuarioId(token));
    }

    /**
     * Historial de precios, del más reciente al más antiguo. Con {@code estacionId}, el de esa estación; sin él, el
     * de toda la empresa o, en modo celda, el de la sede si tiene precios propios.
     */
    @GetMapping("/{id}/precios")
    public List<PrecioResponse> historial(@PathVariable Integer id, @RequestParam(required = false) Short estacionId) {
        return servicio.historial(id, estacionId);
    }

    /** El precio que cobra cada estación (solo lectura; ADMIN y DUENO). Con ms-precios, cada una tiene el suyo. */
    @GetMapping("/{id}/precios-por-estacion")
    public List<PrecioPorEstacionResponse> preciosPorEstacion(@PathVariable Integer id) {
        return servicio.preciosPorEstacion(id);
    }

    /** Id del usuario que hace la petición, tomado del claim "uid" del token. */
    private static Integer usuarioId(Jwt token) {
        return ((Number) token.getClaim("uid")).intValue();
    }
}
