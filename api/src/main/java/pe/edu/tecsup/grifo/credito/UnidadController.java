package pe.edu.tecsup.grifo.credito;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.UnidadRequest;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.UnidadResponse;

/** Padrón de unidades de una empresa con crédito. Consultar: ADMIN y DUENO. Gestionar: ADMIN. */
@RestController
@RequestMapping("/api/v1/clientes/{clienteId}/unidades")
public class UnidadController {

    private final UnidadService servicio;

    public UnidadController(UnidadService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public List<UnidadResponse> listar(@PathVariable Integer clienteId) {
        return servicio.listar(clienteId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public UnidadResponse crear(@PathVariable Integer clienteId, @Valid @RequestBody UnidadRequest datos) {
        return servicio.crear(clienteId, datos);
    }

    @PutMapping("/{unidadId}")
    public UnidadResponse actualizar(@PathVariable Integer clienteId, @PathVariable Integer unidadId,
            @Valid @RequestBody UnidadRequest datos) {
        return servicio.actualizar(clienteId, unidadId, datos);
    }
}
