package pe.edu.tecsup.grifo.facturacion.sunat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** El servicio web de SUNAT (sendBill y getStatusCdr) contra un SUNAT de prueba local. */
class ClienteSunatTest {

    private static final String NOMBRE = "20600000005-03-B001-4";
    private SunatDePrueba sunat;

    @BeforeEach
    void iniciar() {
        sunat = new SunatDePrueba();
    }

    @AfterEach
    void cerrar() {
        sunat.close();
    }

    private ClienteSunat cliente(Duration respuesta, boolean conConsulta) {
        return new ClienteSunat(sunat.url(), conConsulta ? sunat.url() : null, "20600000005MODDATOS", "MODDATOS",
                Duration.ofSeconds(2), respuesta);
    }

    @Test
    void envioArmaElZipYLaSeguridad() throws Exception {
        byte[] xml = "<Invoice>prueba</Invoice>".getBytes(StandardCharsets.UTF_8);
        sunat.responderCdr("0", "aceptada", List.of());

        byte[] cdr = cliente(Duration.ofSeconds(5), false).enviar(NOMBRE, xml);

        String pedido = sunat.pedidos().getFirst();
        assertThat(pedido).contains("<fileName>" + NOMBRE + ".zip</fileName>")
                .contains("<wsse:Username>20600000005MODDATOS</wsse:Username>");
        assertThat(sunat.xmlRecibidos(NOMBRE + ".zip")).singleElement().isEqualTo(xml);
        assertThat(Cdr.leer(cdr).codigo()).isEqualTo("0");
    }

    @Test
    void faultDaElCodigo() {
        sunat.responderFalla("soap-env:Client.2017", "El numero de RUC del receptor no es valido");
        assertThatThrownBy(() -> cliente(Duration.ofSeconds(5), false).enviar(NOMBRE, new byte[] {1}))
                .isInstanceOfSatisfying(FallaSunat.class, f -> {
                    assertThat(f.codigo()).isEqualTo("2017");
                    assertThat(f.getMessage()).isEqualTo("El numero de RUC del receptor no es valido");
                });
    }

    @Test
    void noSoapEsErrorTemporal() {
        sunat.responderTexto(502, "<html>Mantenimiento</html>");
        assertThatThrownBy(() -> cliente(Duration.ofSeconds(5), false).enviar(NOMBRE, new byte[] {1}))
                .isInstanceOf(IOException.class);
    }

    @Test
    void tiempoAgotado() {
        sunat.demorar(Duration.ofSeconds(3));
        long inicio = System.nanoTime();
        assertThatThrownBy(() -> cliente(Duration.ofMillis(500), false).enviar(NOMBRE, new byte[] {1}))
                .isInstanceOf(IOException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - inicio)).isLessThan(Duration.ofSeconds(2));
    }

    @Test
    void consultaDevuelveElCdr() throws Exception {
        sunat.consultaConCdr("0", "aceptada");
        ClienteSunat.EstadoCdr estado = cliente(Duration.ofSeconds(5), true).consultarCdr("20600000005", "03", "B001", 4);
        assertThat(estado.cdr()).isNotNull();
        assertThat(Cdr.leer(estado.cdr()).codigo()).isEqualTo("0");
        assertThat(sunat.pedidos().getFirst()).contains("<rucComprobante>20600000005</rucComprobante>")
                .contains("<numeroComprobante>4</numeroComprobante>");
    }

    @Test
    void consultaSinCdrDaElCodigo() throws Exception {
        sunat.consultaSinCdr("0011", "El comprobante de pago electronico no existe");
        ClienteSunat.EstadoCdr estado = cliente(Duration.ofSeconds(5), true).consultarCdr("20600000005", "03", "B001", 4);
        assertThat(estado.cdr()).isNull();
        assertThat(estado.codigo()).isEqualTo("0011");
    }

    @Test
    void sinConsultaLanza() {
        assertThatThrownBy(() -> cliente(Duration.ofSeconds(5), false).consultarCdr("20600000005", "03", "B001", 4))
                .isInstanceOf(IllegalStateException.class);
    }
}
