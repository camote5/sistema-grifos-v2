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
     * @param vencidos en cola o rechazados cuyo plazo de envío ya pasó
     * @param rechazadosSinResolver todos los rechazados, de cualquier fecha
     * @param faltanDatosEmpresa sin los datos de la empresa no se puede emitir nada
     * @param causas por qué los de la cola no se entregaron, de la causa con más comprobantes a la que menos
     */
    public record EnviosSunatResponse(long enCola, OffsetDateTime colaDesde, long enDuda, long sinFirmar,
            List<PorVencer> vencenPronto, List<PorVencer> vencidos, List<Rechazo> rechazadosRecientes,
            long rechazadosSinResolver, OffsetDateTime certificadoVence, boolean faltaCertificado,
            boolean faltanDatosEmpresa, List<Causa> causas) {
    }

    /**
     * @param causa un código de CausaDeEspera, o SIN_INTENTAR si todavía no se intentó
     * @param desde la emisión del más antiguo con esa causa
     * @param mensaje lo que respondió el proveedor en el más reciente; puede ser nulo
     * @param ejemplo el número completo (SERIE-00000000) del más reciente
     */
    public record Causa(String causa, long cantidad, OffsetDateTime desde, String mensaje, String ejemplo) {
    }

    public record PorVencer(Long id, String numeroCompleto, String tipoDescripcion, OffsetDateTime fechaEmision,
            OffsetDateTime venceEn, String estado) {
    }

    public record Rechazo(Long id, String numeroCompleto, OffsetDateTime fechaEmision, String codigo,
            String mensaje) {
    }
}
