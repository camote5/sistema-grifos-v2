package pe.edu.tecsup.grifo.documento;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Proveedor simulado para desarrollo y pruebas (grifo.documentos.proveedor=simulado). Todo
 * documento existe con un nombre de prueba, salvo los que una prueba registra o marca como
 * inexistentes. Las pruebas también simulan una caída del proveedor.
 */
@Component
@ConditionalOnProperty(name = "grifo.documentos.proveedor", havingValue = "simulado", matchIfMissing = true)
public class ConsultaSimulada implements ConsultaDocumento {

    private final Map<String, Respuesta> registrados = new ConcurrentHashMap<>();
    private final AtomicInteger consultas = new AtomicInteger();
    private volatile boolean sinConexion;

    /** Vuelve al comportamiento inicial. Las pruebas lo llaman antes de empezar. */
    public void reiniciar() {
        registrados.clear();
        consultas.set(0);
        sinConexion = false;
    }

    public void registrar(String numero, Respuesta respuesta) {
        registrados.put(numero, respuesta);
    }

    public void sinConexion(boolean sinConexion) {
        this.sinConexion = sinConexion;
    }

    /** Cuántas veces se consultó al proveedor: las pruebas comprueban que la caché lo evite. */
    public int consultas() {
        return consultas.get();
    }

    @Override
    public String fuente() {
        return "SIMULADO";
    }

    @Override
    public Respuesta consultarDni(String dni) {
        return responder(dni, Respuesta.dni("PERSONA DE PRUEBA " + dni));
    }

    @Override
    public Respuesta consultarRuc(String ruc) {
        return responder(ruc, Respuesta.ruc("EMPRESA DE PRUEBA " + ruc + " S.A.C.", "AV. DE PRUEBA 123, LIMA",
                "ACTIVO", "HABIDO"));
    }

    private Respuesta responder(String numero, Respuesta porDefecto) {
        if (sinConexion) {
            return Respuesta.errorTemporal("Sin conexión con el proveedor (simulado)");
        }
        consultas.incrementAndGet();
        return registrados.getOrDefault(numero, porDefecto);
    }
}
