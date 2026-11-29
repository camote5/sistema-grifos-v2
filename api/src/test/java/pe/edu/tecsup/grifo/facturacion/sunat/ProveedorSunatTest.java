package pe.edu.tecsup.grifo.facturacion.sunat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import pe.edu.tecsup.grifo.facturacion.CausaDeEspera;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Firmado;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Respuesta;
import pe.edu.tecsup.grifo.facturacion.ProveedorElectronico.Resultado;

/** Cómo el adaptador traduce cada respuesta de SUNAT (docs/superpowers/specs/... 6.2). */
class ProveedorSunatTest {

    private static final String CLAVE = "clave-prueba";
    @TempDir
    static Path dir;
    private static Path certificado;
    private SunatDePrueba sunat;

    @BeforeAll
    static void generar() {
        certificado = CertificadoDePrueba.generar(dir, CLAVE, 30);
    }

    @BeforeEach
    void iniciar() {
        sunat = new SunatDePrueba();
    }

    @AfterEach
    void cerrar() {
        sunat.close();
    }

    private ConfiguracionSunat config(String urlConsulta, String archivo, String clave) {
        return new ConfiguracionSunat(sunat.url().toString(), urlConsulta, "MODDATOS", "MODDATOS", archivo, clave,
                Duration.ofSeconds(2), Duration.ofSeconds(2), 3, 7);
    }

    private ProveedorSunat proveedor() {
        return new ProveedorSunat(config(sunat.url().toString(), certificado.toString(), CLAVE), () -> "20600000005");
    }

    private Respuesta enviar() {
        ProveedorSunat p = proveedor();
        return p.enviarFirmado(Documentos.boleta(), p.firmar(Documentos.boleta()));
    }

    @Test
    void aceptado() {
        sunat.responderCdr("0", "La Boleta numero B001-4, ha sido aceptada", List.of());
        ProveedorSunat p = proveedor();
        Firmado firmado = p.firmar(Documentos.boleta());
        Respuesta r = p.enviarFirmado(Documentos.boleta(), firmado);
        assertThat(r.resultado()).isEqualTo(Resultado.ACEPTADO);
        assertThat(r.hash()).isEqualTo(firmado.hash());
        assertThat(r.qr()).isEqualTo(firmado.qr());
        assertThat(r.cdr()).isNotNull();
        assertThat(r.codigo()).isEqualTo("0");
    }

    @Test
    void observadoConNotas() {
        sunat.responderCdr("0", "aceptada", List.of("4252 - dato incorrecto", "4287 - otro"));
        Respuesta r = enviar();
        assertThat(r.resultado()).isEqualTo(Resultado.OBSERVADO);
        assertThat(r.mensaje()).contains("4252 - dato incorrecto").contains("4287 - otro");
    }

    @Test
    void rechazoDelCdr() {
        sunat.responderCdr("2335", "El documento electrónico ingresado ha sido alterado", List.of());
        Respuesta r = enviar();
        assertThat(r.resultado()).isEqualTo(Resultado.RECHAZADO);
        assertThat(r.codigo()).isEqualTo("2335");
        assertThat(r.cdr()).isNotNull();
    }

    @Test
    void falla2017EsRechazo() {
        sunat.responderFalla("soap-env:Client.2017", "El numero de RUC del receptor no es valido");
        assertThat(enviar().resultado()).isEqualTo(Resultado.RECHAZADO);
    }

    @Test
    void falla1032EsRechazo() {
        sunat.responderFalla("soap-env:Client.1032", "El comprobante fue informado previamente en un resumen");
        assertThat(enviar().resultado()).isEqualTo(Resultado.RECHAZADO);
    }

    @Test
    void falla0130EsTemporal() {
        sunat.responderFalla("soap-env:Server.0130", "El sistema no puede responder su solicitud");
        assertThat(enviar().resultado()).isEqualTo(Resultado.ERROR_TEMPORAL);
    }

    @Test
    void laCausaDeCadaFalla() {
        sunat.reiniciar();
        sunat.responderFalla("soap-env:Server.0109", "El sistema no esta disponible");
        assertThat(enviar().causa()).isEqualTo(CausaDeEspera.SUNAT_NO_ATIENDE);
        sunat.reiniciar();
        sunat.responderFalla("soap-env:Server", "Sin codigo");
        assertThat(enviar().causa()).isEqualTo(CausaDeEspera.SUNAT_NO_ATIENDE);
        sunat.reiniciar();
        sunat.responderFalla("soap-env:Client.1033", "registrado previamente");
        assertThat(enviar().causa()).isEqualTo(CausaDeEspera.EN_DUDA);
        sunat.reiniciar();
        sunat.responderFalla("soap-env:Client.2017", "RUC no valido");
        assertThat(enviar().causa()).isNull();
        sunat.reiniciar();
        sunat.responderCdr("", "", List.of());
        assertThat(enviar().causa()).isEqualTo(CausaDeEspera.SUNAT_NO_ATIENDE);
        sunat.reiniciar();
        sunat.responderTexto(401, "<html>Unauthorized</html>");
        assertThat(enviar().causa()).isEqualTo(CausaDeEspera.SUNAT_NO_ATIENDE);
        sunat.close();
        assertThat(enviar().causa()).isEqualTo(CausaDeEspera.SIN_RESPUESTA);
    }

    @Test
    void traducirUnaFallaPorSuCodigo() {
        assertThat(ProveedorSunat.traducir(new FallaSunat("soap-env:Server.0109", "x")).causa())
                .isEqualTo(CausaDeEspera.SUNAT_NO_ATIENDE);
        assertThat(ProveedorSunat.traducir(new FallaSunat("soap-env:Client.1033", "x")).causa())
                .isEqualTo(CausaDeEspera.EN_DUDA);
    }

    @Test
    void falla1033EsEnDuda() {
        sunat.responderFalla("soap-env:Client.1033", "El comprobante fue registrado previamente con otros datos");
        Respuesta r = enviar();
        assertThat(r.resultado()).isEqualTo(Resultado.EN_DUDA);
        assertThat(r.codigo()).isEqualTo("1033");
    }

    @Test
    void caidaDeRedEsTemporal() {
        sunat.responderTexto(502, "<html>Mantenimiento</html>");
        assertThat(enviar().resultado()).isEqualTo(Resultado.ERROR_TEMPORAL);
        sunat.close();
        assertThat(enviar().resultado()).isEqualTo(Resultado.ERROR_TEMPORAL);
    }

    @Test
    void enviaElMismoXmlFirmado() {
        ProveedorSunat p = proveedor();
        Firmado firmado = p.firmar(Documentos.boleta());
        p.enviarFirmado(Documentos.boleta(), firmado);
        p.enviarFirmado(Documentos.boleta(), firmado);
        assertThat(sunat.xmlRecibidos("20600000005-03-B001-4.zip")).hasSize(2)
                .allSatisfy(xml -> assertThat(xml).isEqualTo(firmado.xml()));
    }

    @Test
    void cdrSinCodigoEsTemporal() {
        sunat.responderCdr("", "", List.of());
        assertThat(enviar().resultado()).isEqualTo(Resultado.ERROR_TEMPORAL);
    }

    /** Consulta, envío y otra consulta: lo más que puede tardar un intento contra SUNAT. */
    @Test
    void tiempoMaximoDeUnIntento() {
        assertThat(proveedor().tiempoMaximo()).isEqualTo(Duration.ofSeconds(12));
    }

    @Test
    void consultaSinServicioEsNoDisponible() {
        ProveedorSunat p = new ProveedorSunat(config("", certificado.toString(), CLAVE), () -> "20600000005");
        assertThat(p.consultar("03", "B001", 4).resultado()).isEqualTo(Resultado.NO_DISPONIBLE);
    }

    @Test
    void consultaConCdrLoTraduce() {
        sunat.consultaConCdr("0", "aceptada");
        Respuesta r = proveedor().consultar("01", "F001", 312);
        assertThat(r.resultado()).isEqualTo(Resultado.ACEPTADO);
        assertThat(r.cdr()).isNotNull();
    }

    /** getStatusCdr solo atiende facturas y sus notas: una boleta no se consulta y se reenvía igual. */
    @Test
    void lasBoletasNoSeConsultan() {
        sunat.consultaConCdr("0", "aceptada");
        assertThat(proveedor().consultar("03", "B001", 4).resultado()).isEqualTo(Resultado.NO_DISPONIBLE);
        assertThat(proveedor().consultar("07", "BC01", 1).resultado()).isEqualTo(Resultado.NO_DISPONIBLE);
        assertThat(sunat.pedidos()).isEmpty();
        assertThat(proveedor().consultar("07", "FC01", 1).resultado()).isEqualTo(Resultado.ACEPTADO);
    }

    @Test
    void consultaQueNoLoTieneEsNoExiste() {
        sunat.consultaSinCdr("0011", "El comprobante de pago electronico no existe");
        assertThat(proveedor().consultar("01", "F001", 312).resultado()).isEqualTo(Resultado.NO_EXISTE);
    }

    @Test
    void sinCertificadoArrancaYNoFirma() {
        Path vencido = CertificadoDePrueba.generar(dir, CLAVE, 0);
        List<ConfiguracionSunat> malas = List.of(config("", "", ""),
                config("", dir.resolve("no-existe.p12").toString(), CLAVE),
                config("", certificado.toString(), "clave-equivocada"),
                config("", vencido.toString(), CLAVE));
        for (ConfiguracionSunat mala : malas) {
            ProveedorSunat p = new ProveedorSunat(mala, () -> "20600000005");
            assertThat(p.faltaCertificado()).isTrue();
            assertThat(p.venceCertificado()).isEmpty();
            assertThatThrownBy(() -> p.firmar(Documentos.boleta())).isInstanceOf(IllegalStateException.class)
                    .satisfies(e -> assertThat(e.getMessage()).doesNotContain(CLAVE).doesNotContain("clave-equivocada"));
        }
        ProveedorSunat bueno = proveedor();
        assertThat(bueno.faltaCertificado()).isFalse();
        assertThat(bueno.venceCertificado()).isPresent();
    }

    @Test
    void qrConElFormatoDeSunat() {
        assertThat(TextoQr.de(Documentos.boleta(), "H")).isEqualTo("20600000005|03|B001|4|7.63|50.00|2026-11-03|-|-|H|");
        assertThat(TextoQr.de(Documentos.factura(), "H"))
                .isEqualTo("20600000005|01|F001|312|7.63|50.00|2026-11-03|6|20601234565|H|");
    }
}
