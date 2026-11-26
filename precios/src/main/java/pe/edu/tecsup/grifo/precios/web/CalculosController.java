package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.precios.precio.ServicioDePrecios;

@RestController
@RequestMapping("/api/v1/calculos")
class CalculosController {

    private final ServicioDePrecios servicio;
    private final Consultas consultas;

    CalculosController(ServicioDePrecios servicio, Consultas consultas) {
        this.servicio = servicio;
        this.consultas = consultas;
    }

    @GetMapping
    List<CalculoDto> historial(@RequestParam(required = false) String sede,
            @RequestParam(required = false) String resultado, @RequestParam(required = false) Integer limite) {
        return consultas.calculos(sede, resultado, limite);
    }

    /** Publica un precio retenido con origen FORZADO; el motivo queda guardado. */
    @PostMapping("/{id}/forzar")
    PrecioVigente forzar(@PathVariable Long id, @Valid @RequestBody MotivoDeForzado peticion,
            @AuthenticationPrincipal Jwt jwt) {
        return consultas.aPrecio(servicio.forzar(id, peticion.motivo(), Usuarios.id(jwt)));
    }
}
