package pe.edu.tecsup.grifo.facturacion.sunat;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Envío directo a SUNAT (grifo.sunat.*, docs/v2/backend.md 4.4). Las claves solo llegan por variables
 * de entorno. Los plazos de envío (días calendario desde el día siguiente a la emisión) también sirven
 * para las alertas con cualquier proveedor.
 *
 * @param url servicio billService (beta o producción)
 * @param urlConsulta servicio de consulta de CDR; vacío = sin consulta (el beta no la tiene)
 * @param usuario usuario SOL (sin el RUC, que sale de la empresa)
 * @param certificado ruta del certificado digital PKCS#12, fuera del repositorio
 */
@ConfigurationProperties(prefix = "grifo.sunat")
public record ConfiguracionSunat(String url, String urlConsulta, String usuario, String clave, String certificado,
        String certificadoClave, Duration tiempoConexion, Duration tiempoRespuesta, int plazoFactura,
        int plazoBoleta) {

    public ConfiguracionSunat {
        tiempoConexion = tiempoConexion != null ? tiempoConexion : Duration.ofSeconds(5);
        tiempoRespuesta = tiempoRespuesta != null ? tiempoRespuesta : Duration.ofSeconds(20);
        plazoFactura = plazoFactura > 0 ? plazoFactura : 3;
        plazoBoleta = plazoBoleta > 0 ? plazoBoleta : 7;
    }

    /** Plazo de envío en días de un comprobante (las notas siguen al tipo que referencian). */
    public int plazoDias(String tipo, String tipoReferencia) {
        String tipoQueCuenta = "07".equals(tipo) && tipoReferencia != null ? tipoReferencia : tipo;
        return "01".equals(tipoQueCuenta) ? plazoFactura : plazoBoleta;
    }
}
