package pe.edu.tecsup.grifo.precios.pronostico;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import pe.edu.tecsup.grifo.precios.comun.Fechas;

/**
 * Las señales de contexto (Brent, WTI, dólar de venta) con su variación porcentual frente a hace N días. Se calcula
 * «a un momento»: solo cuentan los datos fechados y leídos hasta ese momento, para poder repasar una lista pasada con lo que se sabía.
 */
@Component
public class Variaciones {

    /** Un dato más viejo que esto ya no es «de hoy». */
    static final Duration VIGENCIA = Duration.ofHours(48);
    private static final Duration TOLERANCIA = Duration.ofDays(1);

    private record Fila(BigDecimal valor, OffsetDateTime fecha) {
    }

    private static final List<String[]> TIPOS = List.of(
            new String[] {"BRENT", "USD", "3"}, new String[] {"WTI", "USD", "3"}, new String[] {"TC_VENTA", "PEN", "7"});

    private final JdbcTemplate jdbc;

    public Variaciones(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** BRENT, WTI y TC_VENTA, en ese orden; una señal ausente viene sin valor y no vigente. */
    public List<Panorama.Senal> senales(OffsetDateTime momento) {
        List<Panorama.Senal> senales = new ArrayList<>();
        for (String[] tipo : TIPOS) {
            senales.add(senal(tipo[0], tipo[1], Integer.parseInt(tipo[2]), momento));
        }
        return senales;
    }

    private Panorama.Senal senal(String tipo, String unidad, int dias, OffsetDateTime momento) {
        Fila ultima = jdbc.query("SELECT valor, coalesce(fecha_dato, leida_en) AS fecha FROM senal WHERE tipo = ?"
                + " AND coalesce(fecha_dato, leida_en) <= ? AND leida_en <= ?"
                + " ORDER BY fecha DESC, leida_en DESC, id DESC LIMIT 1",
                (rs, n) -> new Fila(rs.getBigDecimal("valor"), rs.getObject("fecha", OffsetDateTime.class)),
                tipo, momento, momento).stream().findFirst().orElse(null);
        if (ultima == null) {
            return new Panorama.Senal(tipo, null, unidad, null, null, dias, false);
        }
        OffsetDateTime objetivo = ultima.fecha().minusDays(dias);
        List<Fila> ventana = jdbc.query("SELECT valor, coalesce(fecha_dato, leida_en) AS fecha FROM senal WHERE tipo = ?"
                + " AND coalesce(fecha_dato, leida_en) BETWEEN ? AND ? AND leida_en <= ?"
                + " ORDER BY fecha DESC, leida_en DESC, id DESC",
                (rs, n) -> new Fila(rs.getBigDecimal("valor"), rs.getObject("fecha", OffsetDateTime.class)),
                tipo, objetivo.minus(TOLERANCIA), objetivo.plus(TOLERANCIA), momento);
        Fila referencia = ventana.stream().min(java.util.Comparator.comparing(
                f -> Duration.between(f.fecha(), objetivo).abs())).orElse(null);
        BigDecimal variacion = null;
        if (referencia != null && referencia.valor().signum() != 0) {
            variacion = ultima.valor().subtract(referencia.valor()).divide(referencia.valor(), 10, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100)).setScale(1, RoundingMode.HALF_UP);
        }
        boolean vigente = Duration.between(ultima.fecha(), momento).compareTo(VIGENCIA) <= 0;
        int decimales = "TC_VENTA".equals(tipo) ? 4 : 2;
        return new Panorama.Senal(tipo, ultima.valor().setScale(decimales, RoundingMode.HALF_UP), unidad,
                Fechas.enLima(ultima.fecha()), variacion, dias, vigente);
    }
}
