package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.precios.comun.Fechas;
import pe.edu.tecsup.grifo.precios.precio.Calculo;
import pe.edu.tecsup.grifo.precios.precio.ServicioDePrecios;

/** El dueño es la última instancia: precio manual de emergencia y qué combustibles necesitan su atención. */
@RestController
class EmergenciaController {

    private final ServicioDePrecios servicio;
    private final Consultas consultas;

    EmergenciaController(ServicioDePrecios servicio, Consultas consultas) {
        this.servicio = servicio;
        this.consultas = consultas;
    }

    @PostMapping("/api/v1/precios/emergencia")
    @ResponseStatus(HttpStatus.CREATED)
    EmergenciaDto fijar(@Valid @RequestBody EmergenciaPeticion peticion, @AuthenticationPrincipal Jwt jwt) {
        ServicioDePrecios.ResultadoEmergencia r = servicio.publicarEmergencia(peticion.sede(), peticion.producto(),
                peticion.precio(), peticion.motivo().trim(), Usuarios.id(jwt), Boolean.TRUE.equals(peticion.confirmado()),
                peticion.precioRepetido());
        PrecioVigente p = consultas.aPrecio(r.publicado());
        return new EmergenciaDto(p.sede(), p.producto(), p.precio(), p.version(), Fechas.enLima(p.vigenteDesde()),
                p.origen(), r.precioAnterior(), r.advertencia());
    }

    /** Libera la emergencia: el modo automático vuelve a calcular y el revisor decide. */
    @PostMapping("/api/v1/precios/emergencia/{sede}/{producto}/liberar")
    LiberacionDto liberar(@PathVariable String sede, @PathVariable String producto, @AuthenticationPrincipal Jwt jwt) {
        CalculoDto calculo = servicio.liberarEmergencia(sede, producto, Usuarios.id(jwt)).map(Calculo::getId)
                .flatMap(consultas::calculo).orElse(null);
        return new LiberacionDto(true, calculo);
    }

    /** Los combustibles por sede que requieren intervención y las emergencias en vigor. */
    @GetMapping("/api/v1/intervencion")
    IntervencionDto intervencion() {
        return consultas.intervencion();
    }
}
