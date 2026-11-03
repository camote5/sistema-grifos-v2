package pe.edu.tecsup.grifo.facturacion;

import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.facturacion.dto.ComprobanteDtos.ComprobanteResponse;
import pe.edu.tecsup.grifo.facturacion.dto.ComprobanteDtos.NotaCreditoRequest;

/**
 * Comprobantes electrónicos. Consultar: las personas del grifo (el operador, los de sus ventas).
 * Anular con nota de crédito y reintentar el envío: ADMIN.
 */
@RestController
@RequestMapping("/api/v1/comprobantes")
public class ComprobanteController {

    private final ComprobanteService servicio;
    private final EmisorComprobantes emisor;
    private final ConfiguracionFacturacion config;

    public ComprobanteController(ComprobanteService servicio, EmisorComprobantes emisor,
            ConfiguracionFacturacion config) {
        this.servicio = servicio;
        this.emisor = emisor;
        this.config = config;
    }

    @GetMapping
    public List<ComprobanteResponse> listar(@RequestParam(required = false) LocalDate fecha,
            @RequestParam(required = false) String estado, @RequestParam(required = false) String tipo,
            @RequestParam(required = false) Short estacionId, @AuthenticationPrincipal Jwt token) {
        return servicio.listar(fecha, estado, tipo, estacionId, Sesion.de(token));
    }

    @GetMapping("/{id}")
    public ComprobanteResponse buscar(@PathVariable Long id, @AuthenticationPrincipal Jwt token) {
        return servicio.buscar(id, Sesion.de(token));
    }

    /** Guarda la nota de crédito y luego intenta enviarla, igual que una venta. */
    @PostMapping("/{id}/nota-credito")
    @ResponseStatus(HttpStatus.CREATED)
    public ComprobanteResponse anular(@PathVariable Long id, @Valid @RequestBody NotaCreditoRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        Sesion sesion = Sesion.de(token);
        Long nota = servicio.anularConNotaDeCredito(id, solicitud.motivo(), solicitud.descripcion(), sesion);
        if (config.envioInmediato()) {
            emisor.programar(nota);
        }
        return servicio.buscar(nota, sesion);
    }

    @PostMapping("/{id}/reintentar")
    public ComprobanteResponse reintentar(@PathVariable Long id, @AuthenticationPrincipal Jwt token) {
        servicio.reintentar(id);
        emisor.programar(id);
        return servicio.buscar(id, Sesion.de(token));
    }
}
