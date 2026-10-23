package pe.edu.tecsup.grifo.inventario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import pe.edu.tecsup.grifo.inventario.dto.MermaResponse;
import pe.edu.tecsup.grifo.inventario.dto.StockResponse;

/**
 * Pruebas unitarias de GRIFO-29 sobre el cálculo de la merma (GRIFO-27), sin base de datos: el
 * stock teórico (GRIFO-26) y las mediciones se simulan con Mockito, así cada escenario fija
 * exactamente lo recibido, lo despachado y lo medido.
 *
 * Línea de tiempo de cada escenario: medición anterior en T0 y última medición en T1.
 * teórico = medido en T0 + (recibido T1 − recibido T0) − (despachado T1 − despachado T0).
 */
class MermaServiceTest {

    private static final OffsetDateTime T0 = OffsetDateTime.parse("2026-10-15T06:00:00-05:00");
    private static final OffsetDateTime T1 = OffsetDateTime.parse("2026-10-15T22:00:00-05:00");

    private MedicionTanqueRepository mediciones;
    private StockService stock;
    private MermaService servicio;

    @BeforeEach
    void preparar() {
        mediciones = mock(MedicionTanqueRepository.class);
        stock = mock(StockService.class);
        servicio = new MermaService(mediciones, stock);
    }

    // ---------- escenarios con dos mediciones ----------

    /** Escenarios de una jornada en un tanque de 10 000 gal. */
    @ParameterizedTest(name = "{0}: teórico {7}, merma {8} gal ({9} %)")
    @CsvSource({
            // escenario,            T0 medido, rec T0, desp T0, rec T1, desp T1, medido T1, teórico, merma, %
            "sin pérdida,            4000,      5000,   1000,    7000,   1500,    5500,      5500,    0,     0.00",
            "faltante normal,        4000,      5000,   1000,    7000,   1500,    5480,      5500,    20,    0.36",
            "sobrante,               4000,      5000,   1000,    7000,   1500,    5510,      5500,    -10,   -0.18",
            "sin movimientos,        3000,      5000,   2000,    5000,   2000,    2990,      3000,    10,    0.33",
            "solo despachos,         8000,      9000,   1000,    9000,   4500,    4450,      4500,    50,    1.11",
            "recepción en el turno,  1200,      9000,   7800,    15000,  8300,    6650,      6700,    50,    0.75",
            "redondeo hacia arriba,  400,       400,    0,       400,    0,       399.98,    400,     0.02,  0.01",
            "redondeo hacia abajo,   1000,      1000,   0,       1000,   0,       999.951,   1000,    0.049, 0.00",
    })
    void escenariosDeMermaEntreDosMediciones(String escenario, String medidoT0, String recibidoT0,
            String despachadoT0, String recibidoT1, String despachadoT1, String medidoT1, String teorico,
            String merma, String porcentaje) {
        conStock(Map.of(T0, stockCon(recibidoT0, despachadoT0), T1, stockCon(recibidoT1, despachadoT1)));
        conMediciones(medicion(T1, medidoT1), medicion(T0, medidoT0));

        MermaResponse respuesta = servicio.calcularMerma(1, null);

        assertThat(respuesta.calculada()).isTrue();
        assertThat(respuesta.teoricoGal()).isEqualByComparingTo(teorico);
        assertThat(respuesta.mermaGal()).isEqualByComparingTo(merma);
        assertThat(respuesta.porcentaje()).isEqualByComparingTo(porcentaje);
    }

    @Test
    void lasEntradasYSalidasSonSoloLasDelPeriodo() {
        conStock(Map.of(T0, stockCon("5000", "1000"), T1, stockCon("7000", "1500")));
        conMediciones(medicion(T1, "5480"), medicion(T0, "4000"));

        MermaResponse respuesta = servicio.calcularMerma(1, null);

        assertThat(respuesta.inicialGal()).isEqualByComparingTo("4000");
        assertThat(respuesta.entradasGal()).isEqualByComparingTo("2000");
        assertThat(respuesta.salidasGal()).isEqualByComparingTo("500");
        assertThat(respuesta.desde()).isEqualTo(T0);
        assertThat(respuesta.hasta()).isEqualTo(T1);
    }

    // ---------- una sola medición ----------

    @Test
    void conUnaSolaMedicionElPeriodoEmpiezaEnCero() {
        conStock(Map.of(T1, stockCon("6000", "1500")));
        conMediciones(medicion(T1, "4470"));

        MermaResponse respuesta = servicio.calcularMerma(1, null);

        assertThat(respuesta.desde()).isNull();
        assertThat(respuesta.inicialGal()).isEqualByComparingTo("0");
        assertThat(respuesta.teoricoGal()).isEqualByComparingTo("4500");
        assertThat(respuesta.mermaGal()).isEqualByComparingTo("30");
        assertThat(respuesta.porcentaje()).isEqualByComparingTo("0.67");
    }

    // ---------- casos sin porcentaje o sin datos ----------

    @Test
    void sinMedicionesNoHayDatosSuficientes() {
        conStock(Map.of());
        conMediciones();

        MermaResponse respuesta = servicio.calcularMerma(1, null);

        assertThat(respuesta.calculada()).isFalse();
        assertThat(respuesta.mensaje()).isEqualTo("No hay datos suficientes: el tanque TQ-01 no tiene mediciones físicas");
        assertThat(respuesta.mermaGal()).isNull();
        assertThat(respuesta.porcentaje()).isNull();
    }

    @Test
    void conTeoricoCeroNoSeCalculaPorcentaje() {
        conStock(Map.of(T1, stockCon("0", "0")));
        conMediciones(medicion(T1, "0"));

        MermaResponse respuesta = servicio.calcularMerma(1, null);

        assertThat(respuesta.mermaGal()).isEqualByComparingTo("0");
        assertThat(respuesta.porcentaje()).isNull();
    }

    @Test
    void unTeoricoNegativoTampocoTienePorcentaje() {
        // Despachos registrados sin su recepción: el teórico queda negativo y el % no tiene sentido.
        conStock(Map.of(T1, stockCon("0", "200")));
        conMediciones(medicion(T1, "0"));

        MermaResponse respuesta = servicio.calcularMerma(1, null);

        assertThat(respuesta.teoricoGal()).isEqualByComparingTo("-200");
        assertThat(respuesta.porcentaje()).isNull();
    }

    // ---------- corte por fecha ----------

    @Test
    void conFechaElCorteEsElUltimoMicrosegundoDeEseDia() {
        conStock(Map.of());
        conMediciones();
        ArgumentCaptor<OffsetDateTime> corte = ArgumentCaptor.forClass(OffsetDateTime.class);

        servicio.calcularMerma(1, LocalDate.of(2026, 10, 15));

        org.mockito.Mockito.verify(mediciones)
                .findTop2ByTanqueIdAndFechaHoraLessThanEqualOrderByFechaHoraDescIdDesc(eq(1), corte.capture());
        assertThat(corte.getValue()).isEqualTo(OffsetDateTime.parse("2026-10-15T23:59:59.999999-05:00"));
    }

    // ---------- utilidades ----------

    /** Stock teórico simulado: para cada instante, lo recibido y lo despachado hasta entonces. */
    private void conStock(Map<OffsetDateTime, String[]> porInstante) {
        when(stock.calcularStock(eq(1), any(OffsetDateTime.class))).thenAnswer(invocacion -> {
            String[] valores = porInstante.getOrDefault(invocacion.getArgument(1), new String[] {"0", "0"});
            BigDecimal recibido = new BigDecimal(valores[0]);
            BigDecimal despachado = new BigDecimal(valores[1]);
            BigDecimal saldo = recibido.subtract(despachado);
            return new StockResponse(1, (short) 1, "TQ-01", "Gasohol 90", true, new BigDecimal("10000"), recibido, despachado,
                    saldo, new BigDecimal("10000").subtract(saldo), BigDecimal.ZERO, "NORMAL", "GAL");
        });
    }

    private static String[] stockCon(String recibido, String despachado) {
        return new String[] {recibido, despachado};
    }

    private void conMediciones(MedicionTanque... deLaMasReciente) {
        when(mediciones.findTop2ByTanqueIdAndFechaHoraLessThanEqualOrderByFechaHoraDescIdDesc(eq(1), any()))
                .thenReturn(new ArrayList<>(List.of(deLaMasReciente)));
    }

    private static MedicionTanque medicion(OffsetDateTime fechaHora, String volumen) {
        return new MedicionTanque(null, fechaHora, new BigDecimal(volumen), MedicionTanque.MANUAL, 1);
    }
}
