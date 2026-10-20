package pe.edu.tecsup.grifo.despacho;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.despacho.dto.DespachoDtos.DespachoRequest;
import pe.edu.tecsup.grifo.despacho.dto.DespachoDtos.DespachoResponse;

/**
 * Despachos (GRIFO-38). Registrar: PLAYERO y ADMIN. Consultar: cualquier rol, porque el cajero
 * cobra a partir del despacho. Permisos en SeguridadConfig, bajo /api/v1/despachos.
 */
@RestController
@RequestMapping("/api/v1/despachos")
public class DespachoController {

    private final DespachoService servicio;

    public DespachoController(DespachoService servicio) {
        this.servicio = servicio;
    }

    /** Despachos de un día. Sin fecha, los de hoy. Filtros opcionales: mangueraId y trabajadorId. */
    @GetMapping
    public List<DespachoResponse> listar(@RequestParam(required = false) LocalDate fecha,
            @RequestParam(required = false) Integer mangueraId, @RequestParam(required = false) Integer trabajadorId) {
        return servicio.listar(fecha, mangueraId, trabajadorId);
    }

    @GetMapping("/{id}")
    public DespachoResponse buscar(@PathVariable Long id) {
        return servicio.buscar(id);
    }

    /**
     * 201 si el despacho es nuevo. 200 con el despacho ya guardado si la app reenvía el mismo
     * uuidDispositivo: así puede reintentar sin miedo a duplicar.
     */
    @PostMapping
    public ResponseEntity<DespachoResponse> registrar(@Valid @RequestBody DespachoRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        var registro = servicio.registrar(solicitud, ((Number) token.getClaim("uid")).intValue());
        return ResponseEntity.status(registro.nuevo() ? HttpStatus.CREATED : HttpStatus.OK).body(registro.despacho());
    }
}
