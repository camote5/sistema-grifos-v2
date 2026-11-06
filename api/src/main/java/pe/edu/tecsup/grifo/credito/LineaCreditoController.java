package pe.edu.tecsup.grifo.credito;

import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pe.edu.tecsup.grifo.comun.Sesion;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.LineaRequest;
import pe.edu.tecsup.grifo.credito.dto.CreditoDtos.LineaResponse;

/** La línea de crédito de una empresa: estado, límite e historial. Consultar: ADMIN y DUENO. Cambiar: ADMIN. */
@RestController
@RequestMapping("/api/v1/clientes/{clienteId}/linea")
public class LineaCreditoController {

    private final LineaCreditoService servicio;

    public LineaCreditoController(LineaCreditoService servicio) {
        this.servicio = servicio;
    }

    @GetMapping
    public LineaResponse linea(@PathVariable Integer clienteId) {
        return servicio.linea(clienteId);
    }

    @PostMapping
    public LineaResponse cambiar(@PathVariable Integer clienteId, @Valid @RequestBody LineaRequest datos,
            @AuthenticationPrincipal Jwt token) {
        return servicio.cambiar(clienteId, datos, Sesion.de(token));
    }
}
