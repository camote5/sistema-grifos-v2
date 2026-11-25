package pe.edu.tecsup.grifo.producto;

import io.swagger.v3.oas.annotations.Hidden;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Aviso interno de ms-precios: «hay precios nuevos». Solo dispara el sincronizador y responde 202 sin esperarlo. Lo
 * protege la clave de servicio (comparada en tiempo constante), no un token; nginx lo bloquea hacia internet.
 */
@RestController
@Hidden
public class AvisoDePreciosController {

    private final SincronizadorDePrecios sincronizador;
    private final byte[] clave;

    public AvisoDePreciosController(SincronizadorDePrecios sincronizador,
            @Value("${grifo.precios.clave-servicio:}") String clave) {
        this.sincronizador = sincronizador;
        this.clave = clave.getBytes(StandardCharsets.UTF_8);
    }

    @PostMapping("/api/v1/interno/precios/aviso")
    public ResponseEntity<?> aviso(@RequestHeader(value = "X-Grifo-Servicio", required = false) String enviada) {
        boolean valida = clave.length > 0 && enviada != null
                && MessageDigest.isEqual(enviada.getBytes(StandardCharsets.UTF_8), clave);
        if (!valida) {
            ProblemDetail problema = ProblemDetail.forStatusAndDetail(HttpStatus.UNAUTHORIZED,
                    "La clave de servicio no es válida");
            problema.setTitle("No autenticado");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_PROBLEM_JSON)
                    .body(problema);
        }
        sincronizador.sincronizarEnSegundoPlano();
        return ResponseEntity.accepted().build();
    }
}
