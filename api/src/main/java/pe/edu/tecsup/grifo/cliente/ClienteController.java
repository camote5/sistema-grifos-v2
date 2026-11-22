package pe.edu.tecsup.grifo.cliente;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteActualizacion;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteRequest;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.ClienteResponse;
import pe.edu.tecsup.grifo.cliente.dto.ClienteDtos.DocumentoConsultado;
import pe.edu.tecsup.grifo.comun.Cursor;
import pe.edu.tecsup.grifo.comun.Sesion;

/** Clientes con crédito. Consultar: las personas del grifo. Registrar y editar: ADMIN. */
@RestController
@RequestMapping("/api/v1/clientes")
public class ClienteController {

    private final ClienteService servicio;

    public ClienteController(ClienteService servicio) {
        this.servicio = servicio;
    }

    /**
     * Sin limite responde todos, como siempre. Con limite (1 a 200) responde esa parte, y si quedan más pone en
     * X-Siguiente el cursor que se envía como antesDe para pedir la siguiente.
     */
    @GetMapping
    public ResponseEntity<List<ClienteResponse>> listar(@RequestParam(required = false) String q,
            @RequestParam(required = false) @Min(1) @Max(200) Integer limite,
            @RequestParam(required = false) String antesDe) {
        Cursor cursor = antesDe == null ? null : Cursor.decodificar(antesDe);
        ClienteService.Parte parte = servicio.listar(q, limite, cursor);
        ResponseEntity.BodyBuilder respuesta = ResponseEntity.ok();
        if (parte.siguiente() != null) {
            respuesta.header("X-Siguiente", parte.siguiente().codificar());
        }
        return respuesta.body(parte.clientes());
    }

    /** Autocompletar en la terminal: valida el documento y trae el nombre si ya se conoce. */
    @GetMapping("/documento/{numero}")
    public DocumentoConsultado porDocumento(@PathVariable String numero) {
        return servicio.porDocumento(numero);
    }

    @GetMapping("/{id}")
    public ClienteResponse buscar(@PathVariable Integer id) {
        return servicio.buscar(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ClienteResponse crear(@Valid @RequestBody ClienteRequest datos) {
        return servicio.crear(datos);
    }

    @PutMapping("/{id}")
    public ClienteResponse actualizar(@PathVariable Integer id, @Valid @RequestBody ClienteActualizacion cambios,
            @AuthenticationPrincipal Jwt token) {
        return servicio.actualizar(id, cambios, Sesion.de(token).usuarioId());
    }
}
