package pe.edu.tecsup.grifo.facturacion;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Respuesta;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Resultado;

/**
 * Un comprobante en duda (docs/superpowers/specs/2026-11-03-emisor-see-sunat-design.md 6.2): no se sabe
 * si SUNAT lo recibió. Sigue ENVIADO, en cola y vigente para su venta, hasta que la consulta lo resuelva.
 */
class ComprobanteEnDudaTest {

    private static final OffsetDateTime T0 = OffsetDateTime.parse("2026-11-03T09:00:00-05:00");

    private static Comprobante boleta() {
        return new Comprobante(null, new SerieComprobante(null, "03", "B001"), 4, T0, DatosCliente.SIN_DOCUMENTO,
                new BigDecimal("42.37"), new BigDecimal("7.63"), new BigDecimal("50.00"), null, null, null, 1);
    }

    @Test
    void enDudaSigueEnviadoYGuardaDesde() {
        Comprobante c = boleta();
        c.reclamar(T0, Duration.ofSeconds(30));
        OffsetDateTime t1 = T0.plusMinutes(1);
        c.registrar(Respuesta.enDuda("1033", "registrado previamente"), t1);

        assertThat(c.getEstado()).isEqualTo(Comprobante.ENVIADO);
        assertThat(c.enDuda()).isTrue();
        assertThat(c.getEnDudaDesde()).isEqualTo(t1);
        assertThat(c.getCodigoRespuesta()).isEqualTo("1033");

        c.registrar(Respuesta.enDuda("1033", "registrado previamente"), t1.plusHours(1));
        assertThat(c.getEnDudaDesde()).isEqualTo(t1);
    }

    @Test
    void aceptadoLimpiaLaDuda() {
        Comprobante c = boleta();
        c.reclamar(T0, Duration.ofSeconds(30));
        c.registrar(Respuesta.enDuda("1033", "registrado previamente"), T0.plusMinutes(1));
        c.registrar(new Respuesta(Resultado.ACEPTADO, "0", "aceptada", "H", "QR", null, null, null, null),
                T0.plusMinutes(2));

        assertThat(c.getEstado()).isEqualTo(Comprobante.ACEPTADO);
        assertThat(c.enDuda()).isFalse();
        assertThat(c.getHash()).isEqualTo("H");
    }

    @Test
    void rechazadoGuardaLosEnlaces() {
        Comprobante c = boleta();
        c.reclamar(T0, Duration.ofSeconds(30));
        c.registrar(new Respuesta(Resultado.RECHAZADO, "2335", "alterado", null, null, null, "/xml", "/cdr", null),
                T0.plusMinutes(1));
        assertThat(c.getEstado()).isEqualTo(Comprobante.RECHAZADO);
        assertThat(c.getEnlaceXml()).isEqualTo("/xml");
        assertThat(c.getEnlaceCdr()).isEqualTo("/cdr");
    }

    @Test
    void firmadoGuardaHashYQrSinCambiarElEstado() {
        Comprobante c = boleta();
        c.firmado("H1", "QR1");

        assertThat(c.getHash()).isEqualTo("H1");
        assertThat(c.getQr()).isEqualTo("QR1");
        assertThat(c.getEstado()).isEqualTo(Comprobante.PENDIENTE);
    }
}
