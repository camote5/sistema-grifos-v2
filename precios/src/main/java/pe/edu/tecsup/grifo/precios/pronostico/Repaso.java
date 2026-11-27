package pe.edu.tecsup.grifo.precios.pronostico;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Entrada;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Evaluacion;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Resultado;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Sentido;
import pe.edu.tecsup.grifo.precios.pronostico.ArbolDeConocimiento.Umbrales;

/**
 * El repaso del árbol: por cada lista leída con una anterior, lo evalúa con las señales de su víspera (el momento en
 * que empezó a regir) y lo compara con lo que la lista hizo de verdad. De ahí sale la tasa de acierto: la
 * «probabilidad» nunca se inventa. Una lista cuya víspera no se puede estimar no se cuenta.
 */
@Component
public class Repaso {

    /** Una lista leída (más antigua primero). */
    public record ListaLeida(long id, OffsetDateTime vigenteDesde) {
    }

    /** Qué anunció el árbol, qué pasó de verdad y cuánto cambió (S/) el producto de referencia, si se sabe. */
    public record Caso(Resultado predicho, Sentido real, BigDecimal cambioDelProducto) {
    }

    public record Resultados(int repasadas, int aciertos, List<Caso> casos) {
    }

    /** La columna de la lista que sigue el producto de referencia del rango y su planta. */
    public record Referencia(String nombre, String tabla, String planta, String columna) {
    }

    private final JdbcTemplate jdbc;
    private final Variaciones variaciones;

    public Repaso(JdbcTemplate jdbc, Variaciones variaciones) {
        this.jdbc = jdbc;
        this.variaciones = variaciones;
    }

    /** Repasa las últimas {@code maximo} listas (cada una frente a su anterior). */
    public Resultados repasar(List<ListaLeida> listas, int maximo, Umbrales umbrales, Referencia referencia) {
        List<Caso> casos = new ArrayList<>();
        int desde = Math.max(1, listas.size() - maximo);
        for (int i = desde; i < listas.size(); i++) {
            ListaLeida lista = listas.get(i);
            ListaLeida anterior = listas.get(i - 1);
            OffsetDateTime vispera = lista.vigenteDesde();
            Evaluacion evaluacion = ArbolDeConocimiento.evaluar(entradaA(vispera, anterior,
                    intervaloMedio(listas.subList(0, i))), umbrales);
            if (evaluacion.resultado() == Resultado.NO_ESTIMABLE) {
                continue;
            }
            Map<String, BigDecimal> antes = valores(anterior.id());
            Map<String, BigDecimal> despues = valores(lista.id());
            BigDecimal cambio = promedioDeCambios(antes, despues);
            if (cambio == null) {
                continue;
            }
            Sentido real = cambio.compareTo(umbrales.cambioMinimoPct()) > 0 ? Sentido.SUBE
                    : cambio.compareTo(umbrales.cambioMinimoPct().negate()) < 0 ? Sentido.BAJA : Sentido.ESTABLE;
            casos.add(new Caso(evaluacion.resultado(), real, cambioDelProducto(referencia, antes, despues)));
        }
        int aciertos = (int) casos.stream().filter(c -> c.predicho().sentido() == c.real()).count();
        return new Resultados(casos.size(), aciertos, casos);
    }

    /** La entrada del árbol en un momento: lo que no es vigente o no tiene historial llega como {@code null}. */
    public Entrada entradaA(OffsetDateTime momento, ListaLeida ultimaLista, BigDecimal intervaloMedio) {
        BigDecimal brent = null;
        BigDecimal dolar = null;
        for (Panorama.Senal s : variaciones.senales(momento)) {
            if (!s.vigente()) {
                continue;
            }
            if ("BRENT".equals(s.tipo())) {
                brent = s.variacionPct();
            } else if ("TC_VENTA".equals(s.tipo())) {
                dolar = s.variacionPct();
            }
        }
        Long dias = ultimaLista == null ? null
                : Math.max(0, Duration.between(ultimaLista.vigenteDesde(), momento).toDays());
        return new Entrada(brent, dolar, dias, intervaloMedio);
    }

    /** Promedio de días entre listas consecutivas, a un decimal; {@code null} con menos de dos listas. */
    public static BigDecimal intervaloMedio(List<ListaLeida> listas) {
        if (listas.size() < 2) {
            return null;
        }
        Duration total = Duration.between(listas.get(0).vigenteDesde(), listas.get(listas.size() - 1).vigenteDesde());
        if (total.isZero() || total.isNegative()) {
            return null;
        }
        return BigDecimal.valueOf(total.toSeconds())
                .divide(BigDecimal.valueOf(86400L * (listas.size() - 1)), 1, RoundingMode.HALF_UP);
    }

    private Map<String, BigDecimal> valores(long listaId) {
        Map<String, BigDecimal> valores = new HashMap<>();
        jdbc.query("SELECT tabla, planta, columna, valor FROM valor_lista WHERE lista_id = ?", rs -> {
            valores.put(clave(rs.getString("tabla"), rs.getString("planta"), rs.getString("columna")),
                    rs.getBigDecimal("valor"));
        }, listaId);
        return valores;
    }

    private static String clave(String tabla, String planta, String columna) {
        return tabla + "|" + planta + "|" + columna;
    }

    /** Promedio del cambio % de los valores comunes de las dos listas; {@code null} si no hay ninguno comparable. */
    static BigDecimal promedioDeCambios(Map<String, BigDecimal> antes, Map<String, BigDecimal> despues) {
        BigDecimal suma = BigDecimal.ZERO;
        int n = 0;
        for (Map.Entry<String, BigDecimal> e : antes.entrySet()) {
            BigDecimal nuevo = despues.get(e.getKey());
            if (nuevo == null || e.getValue().signum() <= 0) {
                continue;
            }
            suma = suma.add(nuevo.subtract(e.getValue()).divide(e.getValue(), 10, RoundingMode.HALF_UP)
                    .multiply(BigDecimal.valueOf(100)));
            n++;
        }
        return n == 0 ? null : suma.divide(BigDecimal.valueOf(n), 4, RoundingMode.HALF_UP);
    }

    private static BigDecimal cambioDelProducto(Referencia r, Map<String, BigDecimal> antes,
            Map<String, BigDecimal> despues) {
        if (r == null) {
            return null;
        }
        BigDecimal a = antes.get(clave(r.tabla(), r.planta(), r.columna()));
        BigDecimal d = despues.get(clave(r.tabla(), r.planta(), r.columna()));
        return a == null || d == null ? null : d.subtract(a).setScale(2, RoundingMode.HALF_UP);
    }
}
