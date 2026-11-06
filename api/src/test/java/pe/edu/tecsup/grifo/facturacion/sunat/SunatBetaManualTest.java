package pe.edu.tecsup.grifo.facturacion.sunat;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import pe.edu.tecsup.grifo.facturacion.DatosCliente;
import pe.edu.tecsup.grifo.facturacion.DocumentoCliente;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico;
import pe.edu.tecsup.grifo.facturacion.DocumentoElectronico.Referencia;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Firmado;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Respuesta;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Resultado;

/**
 * Prueba contra el beta real de SUNAT (usa internet; no corre en el CI). Solo con GRIFO_SUNAT_BETA=1:
 *   GRIFO_SUNAT_BETA=1 ./mvnw -q test -Dtest=SunatBetaManualTest
 * Envía una factura, una boleta y la nota de crédito de la boleta con un certificado de prueba, e
 * imprime lo que respondió SUNAT. Los números salen de la hora para no repetirse entre corridas.
 * El beta responde HTTP 401 a envíos seguidos (menos de ~3 s): se espera entre uno y otro.
 */
@EnabledIfEnvironmentVariable(named = "GRIFO_SUNAT_BETA", matches = "1")
class SunatBetaManualTest {

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(SunatBetaManualTest.class);
    private static final long PAUSA = 3000;

    @Test
    void elBetaAceptaFacturaBoletaYNota() throws Exception {
        Path certificado = CertificadoDePrueba.generar(Files.createTempDirectory("grifo-beta"), "clave-beta", 30);
        ProveedorSunat sunat = new ProveedorSunat(new ConfiguracionSunat(
                "https://e-beta.sunat.gob.pe/ol-ti-itcpfegem-beta/billService", "", "MODDATOS", "MODDATOS",
                certificado.toString(), "clave-beta", Duration.ofSeconds(10), Duration.ofSeconds(60), 3, 7),
                () -> Documentos.EMISOR.ruc());

        int numero = (int) (System.currentTimeMillis() / 1000 % 9_000_000) + 1;
        OffsetDateTime ahora = OffsetDateTime.now(ZoneOffset.ofHours(-5)).withNano(0);
        DocumentoElectronico factura = new DocumentoElectronico(Documentos.EMISOR, "01", "F001", numero, ahora,
                new DatosCliente(DocumentoCliente.RUC, "20601234565", "Transportes Andinos de Prueba S.A.C.",
                        "Av. Industrial 450, Arequipa"),
                "PEN", Documentos.d("42.37"), Documentos.d("7.63"), Documentos.d("50.00"),
                List.of(Documentos.regular()), null, Documentos.TASA, null);
        DocumentoElectronico boleta = new DocumentoElectronico(Documentos.EMISOR, "03", "B001", numero, ahora,
                DatosCliente.SIN_DOCUMENTO, "PEN", Documentos.d("42.37"), Documentos.d("7.63"),
                Documentos.d("50.00"), List.of(Documentos.regular()), null, Documentos.TASA, null);
        DocumentoElectronico nota = new DocumentoElectronico(Documentos.EMISOR, "07", "BC01", numero, ahora,
                DatosCliente.SIN_DOCUMENTO, "PEN", Documentos.d("42.37"), Documentos.d("7.63"),
                Documentos.d("50.00"), List.of(Documentos.regular()),
                new Referencia("03", "B001", numero, "01", "Anulación de la operación"), Documentos.TASA, null);

        DocumentoElectronico facturaACredito = new DocumentoElectronico(Documentos.EMISOR, "01", "F001", numero + 1,
                ahora, factura.cliente(), "PEN", Documentos.d("42.37"), Documentos.d("7.63"), Documentos.d("50.00"),
                List.of(Documentos.regular()), null, Documentos.TASA, new DocumentoElectronico.FormaPago(
                        Documentos.d("50.00"), ahora.toLocalDate().withDayOfMonth(1).plusMonths(1)));

        for (DocumentoElectronico doc : List.of(factura, facturaACredito, boleta, nota)) {
            Thread.sleep(PAUSA);
            Firmado firmado = sunat.firmar(doc);
            Respuesta respuesta = sunat.enviarFirmado(doc, firmado);
            LOG.info("SUNAT beta {}: {} {} — {}", firmado.nombre(), respuesta.resultado(),
                    respuesta.codigo(), respuesta.mensaje());
            assertThat(respuesta.resultado()).isIn(Resultado.ACEPTADO, Resultado.OBSERVADO);
            if (doc == boleta) {
                Thread.sleep(PAUSA);
                Respuesta reenvio = sunat.enviarFirmado(doc, firmado);
                LOG.info("SUNAT beta reenvío idéntico {}: {} {} — {}", firmado.nombre(),
                        reenvio.resultado(), reenvio.codigo(), reenvio.mensaje());
            }
        }
    }
}
