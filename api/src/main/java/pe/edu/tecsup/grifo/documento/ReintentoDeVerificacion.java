package pe.edu.tecsup.grifo.documento;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Tarea que verifica los documentos de las boletas emitidas mientras el proveedor no respondía.
 * Se apaga con grifo.documentos.reintento.activo=false (las pruebas la llaman a mano).
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "grifo.documentos.reintento.activo", havingValue = "true", matchIfMissing = true)
public class ReintentoDeVerificacion {

    private static final int LOTE = 50;

    private final VerificacionDocumentos verificacion;

    public ReintentoDeVerificacion(VerificacionDocumentos verificacion) {
        this.verificacion = verificacion;
    }

    @Scheduled(fixedDelayString = "${grifo.documentos.reintento.intervalo:PT5M}",
            initialDelayString = "${grifo.documentos.reintento.intervalo:PT5M}")
    void reintentar() {
        verificacion.reintentarPendientes(LOTE);
    }
}
