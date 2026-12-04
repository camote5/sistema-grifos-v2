package pe.edu.tecsup.grifo.central.puerta;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import pe.edu.tecsup.grifo.central.comun.Fechas;
import pe.edu.tecsup.grifo.central.comun.RecursoNoEncontradoException;
import pe.edu.tecsup.grifo.central.comun.ReglaDeNegocioException;
import pe.edu.tecsup.grifo.central.sede.Sede;
import pe.edu.tecsup.grifo.central.sede.SedeRepository;

/**
 * Las ventas por mes y sede, para comparar sedes y meses (docs/v2/backend.md 4.23). Salen del consolidado con el mismo
 * criterio que la serie: solo ventas EMITIDA y el mes de Lima. Trae una fila por cada mes y sede del rango, con ceros
 * si no hubo ventas, para que el cliente compare sin rellenar huecos.
 */
@Service
public class VentasPorMes {

    static final int MESES_MAXIMOS = 24;
    private static final Pattern MES = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");
    private static final List<String> ORDEN_DE_UNIDADES = List.of("GAL", "L", "M3", "UND");
    private static final String MES_DE_LIMA = "to_char(v.fecha_hora AT TIME ZONE 'America/Lima', 'YYYY-MM')";
    private static final String FILTRO = " WHERE v.estado = 'EMITIDA' AND v.fecha_hora >= ? AND v.fecha_hora < ?"
            + " AND (?::smallint IS NULL OR v.sede_id = ?)";

    private final SedeRepository sedes;
    private final JdbcTemplate jdbc;

    public VentasPorMes(SedeRepository sedes, JdbcTemplate jdbc) {
        this.sedes = sedes;
        this.jdbc = jdbc;
    }

    public record SedeResumida(int id, String codigo, String nombre) {
    }

    public record Volumen(String unidad, BigDecimal cantidad) {
    }

    public record FilaDeMes(String mes, int sedeId, String sedeCodigo, long ventas, BigDecimal total,
            BigDecimal ticketPromedio, List<Volumen> volumenes) {
    }

    public record TotalDeSede(int sedeId, String sedeCodigo, long ventas, BigDecimal total, BigDecimal ticketPromedio) {
    }

    public record Respuesta(String desde, String hasta, List<SedeResumida> sedes, List<FilaDeMes> meses,
            List<TotalDeSede> totalesPorSede) {
    }

    private record Cifras(long ventas, BigDecimal total) {
    }

    public Respuesta meses(String desdeTexto, String hastaTexto, String codigoDeSede) {
        YearMonth desde = mes(desdeTexto, "desde");
        YearMonth hasta = mes(hastaTexto, "hasta");
        if (desde.getYear() < 2000 || hasta.getYear() > 2100) {
            throw new ReglaDeNegocioException("Los meses deben estar entre 2000 y 2100");
        }
        if (desde.isAfter(hasta)) {
            throw new ReglaDeNegocioException("El mes «desde» no puede ser posterior a «hasta»");
        }
        if (ChronoUnit.MONTHS.between(desde, hasta) + 1 > MESES_MAXIMOS) {
            throw new ReglaDeNegocioException("La comparación admite hasta " + MESES_MAXIMOS + " meses");
        }
        boolean unaSede = codigoDeSede != null && !codigoDeSede.isBlank();
        List<Sede> lasSedes = unaSede ? List.of(sedes.findByCodigo(codigoDeSede.strip())
                .orElseThrow(() -> new RecursoNoEncontradoException("No existe la sede " + codigoDeSede.strip())))
                : sedes.findAllByOrderByCodigo();
        Short sedeId = unaSede ? lasSedes.getFirst().getId() : null;
        Object[] filtro = {Fechas.inicioDelDia(desde.atDay(1)), Fechas.inicioDelDia(hasta.plusMonths(1).atDay(1)),
            sedeId, sedeId};

        // Dos consultas agrupadas: ventas y total por mes y sede; volúmenes por mes, sede y unidad.
        Map<String, Cifras> cifras = new HashMap<>();
        jdbc.query("SELECT " + MES_DE_LIMA + " AS mes, v.sede_id, count(*) AS ventas, sum(v.total) AS total"
                + " FROM consolidado.venta v" + FILTRO + " GROUP BY 1, 2", rs -> {
                    cifras.put(rs.getString("mes") + "|" + rs.getInt("sede_id"),
                            new Cifras(rs.getLong("ventas"), cero(rs.getBigDecimal("total"))));
                }, filtro);
        Map<String, List<Volumen>> volumenes = new HashMap<>();
        jdbc.query("SELECT " + MES_DE_LIMA + " AS mes, v.sede_id, COALESCE(p.unidad, 'GAL') AS unidad,"
                + " COALESCE(sum(d.cantidad), 0) AS cantidad FROM consolidado.venta_detalle d"
                + " JOIN consolidado.venta v ON v.sede_id = d.sede_id AND v.id = d.venta_id"
                + " LEFT JOIN consolidado.producto p ON p.sede_id = d.sede_id AND p.id = d.producto_id" + FILTRO
                + " GROUP BY 1, 2, 3", rs -> {
                    volumenes.computeIfAbsent(rs.getString("mes") + "|" + rs.getInt("sede_id"), k -> new ArrayList<>())
                            .add(new Volumen(rs.getString("unidad"),
                                    rs.getBigDecimal("cantidad").setScale(3, RoundingMode.HALF_UP)));
                }, filtro);

        // La rejilla completa mes × sede, por mes y luego por código de sede.
        List<FilaDeMes> filas = new ArrayList<>();
        Map<Short, Cifras> porSede = new HashMap<>();
        for (YearMonth mes = desde; !mes.isAfter(hasta); mes = mes.plusMonths(1)) {
            for (Sede sede : lasSedes) {
                String clave = mes + "|" + sede.getId();
                Cifras delMes = cifras.getOrDefault(clave, new Cifras(0, BigDecimal.ZERO));
                List<Volumen> suyos = new ArrayList<>(volumenes.getOrDefault(clave, List.of()));
                suyos.sort(Comparator.comparingInt(v -> orden(v.unidad())));
                filas.add(new FilaDeMes(mes.toString(), sede.getId(), sede.getCodigo(), delMes.ventas(),
                        dinero(delMes.total()), ticket(delMes), List.copyOf(suyos)));
                porSede.merge(sede.getId(), delMes,
                        (a, b) -> new Cifras(a.ventas() + b.ventas(), a.total().add(b.total())));
            }
        }
        List<TotalDeSede> totales = lasSedes.stream().map(sede -> {
            Cifras suyas = porSede.getOrDefault(sede.getId(), new Cifras(0, BigDecimal.ZERO));
            return new TotalDeSede(sede.getId(), sede.getCodigo(), suyas.ventas(), dinero(suyas.total()),
                    ticket(suyas));
        }).toList();
        List<SedeResumida> resumidas = lasSedes.stream()
                .map(s -> new SedeResumida(s.getId(), s.getCodigo(), s.getNombre())).toList();
        return new Respuesta(desde.toString(), hasta.toString(), resumidas, filas, totales);
    }

    private static YearMonth mes(String texto, String nombre) {
        if (texto == null || !MES.matcher(texto.strip()).matches()) {
            throw new ReglaDeNegocioException("El mes «" + nombre + "» debe tener la forma AAAA-MM");
        }
        return YearMonth.parse(texto.strip());
    }

    private static BigDecimal cero(BigDecimal valor) {
        return valor == null ? BigDecimal.ZERO : valor;
    }

    private static BigDecimal dinero(BigDecimal valor) {
        return valor.setScale(2, RoundingMode.HALF_UP);
    }

    /** total / ventas a 2 decimales; null si no hubo ventas. */
    private static BigDecimal ticket(Cifras cifras) {
        return cifras.ventas() == 0 ? null
                : cifras.total().divide(BigDecimal.valueOf(cifras.ventas()), 2, RoundingMode.HALF_UP);
    }

    private static int orden(String unidad) {
        int posicion = ORDEN_DE_UNIDADES.indexOf(unidad);
        return posicion < 0 ? ORDEN_DE_UNIDADES.size() : posicion;
    }
}
