package pe.edu.tecsup.grifo.caja;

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
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.AbrirCajaRequest;
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.CajaResponse;
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.CierreRequest;
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.EntregaRequest;
import pe.edu.tecsup.grifo.caja.dto.CajaDtos.MovimientoRequest;
import pe.edu.tecsup.grifo.comun.Sesion;

/**
 * Cajas de los operadores. Abrir y registrar movimientos: el operador desde su terminal.
 * Cerrar: ADMIN. Consultar: las personas del grifo (el operador, solo las suyas).
 */
@RestController
@RequestMapping("/api/v1/cajas")
public class CajaController {

    private final CajaService servicio;

    public CajaController(CajaService servicio) {
        this.servicio = servicio;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CajaResponse abrir(@Valid @RequestBody AbrirCajaRequest solicitud, @AuthenticationPrincipal Jwt token) {
        return servicio.abrir(Sesion.de(token), solicitud.montoInicial());
    }

    @GetMapping("/actual")
    public CajaResponse actual(@AuthenticationPrincipal Jwt token) {
        return servicio.actual(Sesion.de(token));
    }

    @GetMapping
    public List<CajaResponse> listar(@RequestParam(required = false) LocalDate fecha,
            @RequestParam(required = false) String estado, @RequestParam(required = false) Short estacionId,
            @RequestParam(required = false) Integer operadorId, @AuthenticationPrincipal Jwt token) {
        return servicio.listar(fecha, estado, estacionId, operadorId, Sesion.de(token));
    }

    @GetMapping("/{id}")
    public CajaResponse buscar(@PathVariable Integer id, @AuthenticationPrincipal Jwt token) {
        return servicio.buscar(id, Sesion.de(token));
    }

    /** El operador entrega su caja al terminar el turno. */
    @PostMapping("/actual/entrega")
    public CajaResponse entregar(@Valid @RequestBody EntregaRequest solicitud, @AuthenticationPrincipal Jwt token) {
        return servicio.entregar(Sesion.de(token), solicitud.efectivoDeclarado(), solicitud.observacion());
    }

    @PostMapping("/{id}/cierre")
    public CajaResponse cerrar(@PathVariable Integer id, @Valid @RequestBody CierreRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        return servicio.cerrar(id, solicitud.efectivoContado(), solicitud.observacion(), Sesion.de(token));
    }

    @PostMapping("/{id}/movimientos")
    @ResponseStatus(HttpStatus.CREATED)
    public CajaResponse registrarMovimiento(@PathVariable Integer id, @Valid @RequestBody MovimientoRequest solicitud,
            @AuthenticationPrincipal Jwt token) {
        return servicio.registrarMovimiento(id, solicitud, Sesion.de(token));
    }
}
