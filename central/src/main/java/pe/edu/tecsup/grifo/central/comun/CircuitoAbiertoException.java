package pe.edu.tecsup.grifo.central.comun;

import org.springframework.web.client.RestClientException;

/**
 * El cortacircuito de ese destino está abierto: la llamada no se intentó (docs/v2/backend.md 4.25). Es una
 * {@link RestClientException} para que quien ya trataba la caída del destino la trate igual, sin esperar.
 */
public class CircuitoAbiertoException extends RestClientException {

    public CircuitoAbiertoException(String destino) {
        super("Cortacircuito abierto: no se llama a " + destino + " hasta que vuelva a responder");
    }
}
