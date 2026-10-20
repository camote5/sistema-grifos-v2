package pe.edu.tecsup.grifo.tanque;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.tanque.dto.TanqueDtos.TanqueActualizacion;
import pe.edu.tecsup.grifo.tanque.dto.TanqueDtos.TanqueRequest;
import pe.edu.tecsup.grifo.tanque.dto.TanqueDtos.TanqueResponse;

/**
 * Tanques (GRIFO-23). Consultar: cualquier rol. Crear y editar: solo ADMIN. Permisos en
 * SeguridadConfig, bajo /api/v1/tanques. El stock de cada tanque es GRIFO-26.
 */
@RestController
@RequestMapping("/api/v1/tanques")
public class TanqueController {

    private final TanqueService servicio;

    public TanqueController(TanqueService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<TanqueResponse> listar(@RequestParam(defaultValue = "false") boolean soloActivos,
            @RequestParam(required = false) Short estacionId) {
        return servicio.listar(soloActivos, estacionId);
    }

    @GetMapping("/{id}")
    public TanqueResponse buscar(@PathVariable Integer id) {
        return servicio.buscar(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TanqueResponse crear(@Valid @RequestBody TanqueRequest solicitud) {
        return servicio.crear(solicitud);
    }

    /** Edita los niveles de alerta y el estado; la capacidad y el producto no cambian. */
    @PutMapping("/{id}")
    public TanqueResponse actualizar(@PathVariable Integer id, @Valid @RequestBody TanqueActualizacion cambios) {
        return servicio.actualizar(id, cambios);
    }
}
