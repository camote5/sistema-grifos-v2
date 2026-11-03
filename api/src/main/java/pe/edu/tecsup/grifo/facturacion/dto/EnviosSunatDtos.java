package pe.edu.tecsup.grifo.facturacion.dto;

import java.time.OffsetDateTime;
import java.util.List;

/** Estado de los envíos a SUNAT (docs/v2/backend.md 4.4 y 4.8): para el panel, la app y el asistente. */
public final class EnviosSunatDtos {

    private EnviosSunatDtos() {
    }

    /**
     * @param enDuda no se sabe si SUNAT los recibió; se resuelven consultando
     * @param sinFirmar en cola sin XML firmado (solo con el envío directo a SUNAT)
     * @param vencenPronto en cola o rechazados con menos de 24 horas para su plazo de envío
     */
    public record EnviosSunatResponse(long enCola, OffsetDateTime colaDesde, long enDuda, long sinFirmar,
            List<PorVencer> vencenPronto, List<Rechazo> rechazadosRecientes, OffsetDateTime certificadoVence,
            boolean faltaCertificado) {
    }

    public record PorVencer(Long id, String numeroCompleto, String tipoDescripcion, OffsetDateTime fechaEmision,
            OffsetDateTime venceEn, String estado) {
    }

    public record Rechazo(Long id, String numeroCompleto, OffsetDateTime fechaEmision, String codigo,
            String mensaje) {
    }
}
