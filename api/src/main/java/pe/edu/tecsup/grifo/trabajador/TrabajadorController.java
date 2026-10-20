package pe.edu.tecsup.grifo.trabajador;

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
import pe.edu.tecsup.grifo.trabajador.dto.TrabajadorDtos.TrabajadorActualizacion;
import pe.edu.tecsup.grifo.trabajador.dto.TrabajadorDtos.TrabajadorRequest;
import pe.edu.tecsup.grifo.trabajador.dto.TrabajadorDtos.TrabajadorResponse;

/** Trabajadores. Consultar: ADMIN y DUENO. Registrar y editar: ADMIN. */
@RestController
@RequestMapping("/api/v1/trabajadores")
public class TrabajadorController {

    private final TrabajadorService servicio;

    public TrabajadorController(TrabajadorService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<TrabajadorResponse> listar(@RequestParam(required = false) String q,
            @RequestParam(defaultValue = "false") boolean soloActivos) {
        return servicio.listar(q, soloActivos);
    }

    @GetMapping("/{id}")
    public TrabajadorResponse buscar(@PathVariable Integer id) {
        return servicio.buscar(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public TrabajadorResponse crear(@Valid @RequestBody TrabajadorRequest datos) {
        return servicio.crear(datos);
    }

    @PutMapping("/{id}")
    public TrabajadorResponse actualizar(@PathVariable Integer id, @Valid @RequestBody TrabajadorActualizacion cambios) {
        return servicio.actualizar(id, cambios);
    }
}
