package pe.edu.tecsup.grifo.facturacion;

import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import pe.edu.tecsup.grifo.comun.Secretos;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Respuesta;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Resultado;

/**
 * PSE simulado para desarrollo y pruebas (grifo.facturacion.proveedor=simulado). Acepta los
 * comprobantes y devuelve un hash y un QR con el formato de SUNAT; no envía nada a SUNAT.
 * Las pruebas cambian su modo para simular un rechazo o una caída del proveedor.
 */
@Component
@ConditionalOnProperty(name = "grifo.facturacion.proveedor", havingValue = "simulado", matchIfMissing = true)
public class PseSimulado implements ProveedorElectronico {

    public enum Modo {
        ACEPTAR, RECHAZAR, SIN_CONEXION
    }

    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final Map<String, Respuesta> recibidos = new ConcurrentHashMap<>();
    private volatile Modo modo = Modo.ACEPTAR;

    public void cambiarModo(Modo modo) {
        this.modo = modo;
    }

    /**
     * Olvida lo recibido y vuelve a aceptar. Las pruebas lo llaman antes de empezar: al revertir
     * su transacción, la serie reutiliza números que el simulador ya había visto.
     */
    public void reiniciar() {
        recibidos.clear();
        envios.clear();
        modo = Modo.ACEPTAR;
    }

    /** Cuántas veces se envió de verdad cada comprobante: las pruebas comprueban que no se duplique. */
    private final Map<String, Integer> envios = new ConcurrentHashMap<>();

    public int enviosDe(String tipo, String serie, int numero) {
        return envios.getOrDefault(clave(tipo, serie, numero), 0);
    }

    @Override
    public Respuesta enviar(DocumentoElectronico doc) {
        if (modo == Modo.SIN_CONEXION) {
            return Respuesta.errorTemporal(CausaDeEspera.SIN_RESPUESTA, "Sin conexión con el PSE (simulado)");
        }
        String clave = clave(doc.tipo(), doc.serie(), doc.numero());
        envios.merge(clave, 1, Integer::sum);
        Respuesta respuesta;
        if (modo == Modo.RECHAZAR) {
            respuesta = new Respuesta(Resultado.RECHAZADO, "2800", "Rechazo simulado del PSE", null, null, null, null,
                    null, null);
        } else {
            String hash = Base64.getEncoder().encodeToString(
                    Secretos.sha256(clave + "|" + doc.total() + "|" + doc.fechaEmision()).substring(0, 30).getBytes());
            String qr = String.join("|", doc.emisor().ruc(), doc.tipo(), doc.serie(), String.valueOf(doc.numero()),
                    doc.igv().toPlainString(), doc.total().toPlainString(), FECHA.format(doc.fechaEmision()),
                    doc.cliente().tipo().codigoSunat(), doc.cliente().numero() == null ? "-" : doc.cliente().numero(),
                    hash) + "|";
            String base = "https://pse.simulado.local/" + doc.emisor().ruc() + "-" + clave;
            respuesta = new Respuesta(Resultado.ACEPTADO, "0", "La " + descripcion(doc.tipo()) + " "
                    + doc.numeroCompleto() + " ha sido aceptada", hash, qr, base + ".pdf", base + ".xml",
                    base + "-cdr.zip", null);
        }
        recibidos.put(clave, respuesta);
        return respuesta;
    }

    @Override
    public Respuesta consultar(String tipo, String serie, int numero) {
        if (modo == Modo.SIN_CONEXION) {
            return Respuesta.errorTemporal(CausaDeEspera.SIN_RESPUESTA, "Sin conexión con el PSE (simulado)");
        }
        Respuesta respuesta = recibidos.get(clave(tipo, serie, numero));
        return respuesta != null ? respuesta : Respuesta.noExiste();
    }

    private static String clave(String tipo, String serie, int numero) {
        return tipo + "-" + serie + "-" + numero;
    }

    private static String descripcion(String tipo) {
        return switch (tipo) {
            case "01" -> "Factura";
            case "03" -> "Boleta";
            default -> "Nota de Crédito";
        };
    }
}
