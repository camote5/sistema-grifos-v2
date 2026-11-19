package pe.edu.tecsup.grifo.auth;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** La llave pública de firma (JWKS, RFC 7517). Es pública: sirve para verificar tokens, no para crearlos. */
@RestController
public class JwksController {

    private final LlaveDeFirma llave;

    public JwksController(LlaveDeFirma llave) {
        this.llave = llave;
    }

    @GetMapping("/api/v1/auth/jwks")
    public Map<String, Object> jwks() {
        return llave.publica().toJSONObject();
    }
}
