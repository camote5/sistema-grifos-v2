package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.precios.precio.Calculo;
import pe.edu.tecsup.grifo.precios.precio.ServicioDePrecios;

@RestController
@RequestMapping("/api/v1/parametros")
class ParametrosController {

    private final ServicioDePrecios servicio;
    private final Consultas consultas;

    ParametrosController(ServicioDePrecios servicio, Consultas consultas) {
        this.servicio = servicio;
        this.consultas = consultas;
    }

    @GetMapping
    List<ParametroDto> listar() {
        return consultas.parametros();
    }

    /** Cambia flete, margen y límites; recalcula con la lista vigente y publica al instante lo aprobado. */
    @PutMapping("/{sede}/{producto}")
    ParametroDto cambiar(@PathVariable String sede, @PathVariable String producto,
            @Valid @RequestBody ParametroPeticion peticion, @AuthenticationPrincipal Jwt jwt) {
        CalculoDto calculo = servicio.cambiarParametros(sede, producto, peticion.aParametro(), Usuarios.id(jwt))
                .map(Calculo::getId).flatMap(consultas::calculo).orElse(null);
        return consultas.parametro(sede, producto, calculo);
    }
}
