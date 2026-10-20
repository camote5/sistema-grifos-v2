package pe.edu.tecsup.grifo.inventario;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.inventario.dto.MermaResponse;
import pe.edu.tecsup.grifo.inventario.dto.StockResponse;

/**
 * Merma por tanque (GRIFO-27): diferencia entre el inventario teórico y el medido físicamente.
 *
 * El periodo va de la medición anterior a la última. Si solo hay una medición, el periodo empieza
 * en cero y abarca todo el historial del tanque. Las entradas y salidas del periodo salen del
 * stock teórico de GRIFO-26 en cada extremo, así las dos cuentas usan la misma regla.
 */
@Service
public class MermaService {

    private final MedicionTanqueRepository mediciones;
    private final StockService stock;

    public MermaService(MedicionTanqueRepository mediciones, StockService stock) {
        this.mediciones = mediciones;
        this.stock = stock;
    }

    /** Merma de los tanques activos (de una estación, si se indica) al cierre del día (hoy si no se indica). */
    @Transactional(readOnly = true)
    public List<MermaResponse> listar(LocalDate fecha, Short estacionId) {
        return stock.listar(true, estacionId).stream().map(t -> calcularMerma(t.tanqueId(), fecha)).toList();
    }

    /** Merma de un tanque con su última medición hasta el cierre del día indicado (hoy si no se indica). */
    @Transactional(readOnly = true)
    public MermaResponse calcularMerma(Integer tanqueId, LocalDate fecha) {
        OffsetDateTime corte = fecha == null ? Fechas.ahora()
                : fecha.plusDays(1).atStartOfDay(Fechas.ZONA).toOffsetDateTime().minusNanos(1000);
        StockResponse alCorte = stock.calcularStock(tanqueId, corte);
        List<MedicionTanque> ultimas =
                mediciones.findTop2ByTanqueIdAndFechaHoraLessThanEqualOrderByFechaHoraDescIdDesc(tanqueId, corte);
        if (ultimas.isEmpty()) {
            return new MermaResponse(tanqueId, alCorte.tanque(), alCorte.producto(), false,
                    "No hay datos suficientes: el tanque " + alCorte.tanque() + " no tiene mediciones físicas",
                    null, null, null, null, null, null, null, null, null);
        }

        MedicionTanque ultima = ultimas.get(0);
        MedicionTanque anterior = ultimas.size() > 1 ? ultimas.get(1) : null;
        StockResponse fin = stock.calcularStock(tanqueId, ultima.getFechaHora());
        BigDecimal inicial = BigDecimal.ZERO;
        BigDecimal entradas = fin.recibidoGal();
        BigDecimal salidas = fin.despachadoGal();
        if (anterior != null) {
            StockResponse inicio = stock.calcularStock(tanqueId, anterior.getFechaHora());
            inicial = anterior.getVolumenGal();
            entradas = entradas.subtract(inicio.recibidoGal());
            salidas = salidas.subtract(inicio.despachadoGal());
        }
        BigDecimal teorico = inicial.add(entradas).subtract(salidas);
        BigDecimal merma = teorico.subtract(ultima.getVolumenGal());
        BigDecimal porcentaje = teorico.signum() > 0
                ? merma.multiply(BigDecimal.valueOf(100)).divide(teorico, 2, RoundingMode.HALF_UP) : null;
        return new MermaResponse(tanqueId, alCorte.tanque(), alCorte.producto(), true, null,
                anterior != null ? Fechas.enPeru(anterior.getFechaHora()) : null, Fechas.enPeru(ultima.getFechaHora()),
                inicial, entradas, salidas, teorico, ultima.getVolumenGal(), merma, porcentaje);
    }
}
