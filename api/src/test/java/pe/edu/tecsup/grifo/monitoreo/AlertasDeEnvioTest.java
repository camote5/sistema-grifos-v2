package pe.edu.tecsup.grifo.monitoreo;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.facturacion.dto.EnviosSunatDtos.EnviosSunatResponse;
import pe.edu.tecsup.grifo.facturacion.dto.EnviosSunatDtos.PorVencer;

/** Alertas del certificado digital y de la firma (docs/v2/backend.md 4.8). */
class AlertasDeEnvioTest {

    private static EnviosSunatResponse envios(long sinFirmar, java.time.OffsetDateTime vence, boolean falta) {
        return new EnviosSunatResponse(0, null, 0, sinFirmar, List.of(), List.of(), List.of(), 0, vence, falta, false,
                List.of());
    }

    @Test
    void vencidosYFaltaDeEmpresaTienenSuPropiaAlerta() {
        PorVencer vencido = new PorVencer(1L, "B001-00000001", "BOLETA", Fechas.ahora().minusDays(10),
                Fechas.ahora().minusDays(2), "PENDIENTE");
        EnviosSunatResponse e = new EnviosSunatResponse(1, null, 0, 0, List.of(), List.of(vencido), List.of(), 0,
                null, false, true, List.of());
        assertThat(MonitoreoService.alertasDeEnvio(e)).containsExactly(
                "1 comprobante(s) ya vencieron su plazo de envío a SUNAT",
                "Faltan los datos de la empresa emisora: no se pueden emitir comprobantes");
    }

    @Test
    void certificadoPorVencerYSinFirmar() {
        assertThat(MonitoreoService.alertasDeEnvio(envios(2, Fechas.ahora().plusDays(10).plusHours(1), false)))
                .containsExactly("2 comprobante(s) sin firmar: revisa el certificado digital",
                        "El certificado digital vence en 10 día(s)");
    }

    @Test
    void sinCertificado() {
        assertThat(MonitoreoService.alertasDeEnvio(envios(0, null, true)))
                .containsExactly("No hay certificado digital válido: los comprobantes no se pueden firmar");
    }

    @Test
    void certificadoLejanoNoAlerta() {
        assertThat(MonitoreoService.alertasDeEnvio(envios(0, Fechas.ahora().plusDays(200), false))).isEmpty();
    }
}
