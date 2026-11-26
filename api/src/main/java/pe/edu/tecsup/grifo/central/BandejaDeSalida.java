package pe.edu.tecsup.grifo.central;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.inventario.StockService;
import pe.edu.tecsup.grifo.inventario.dto.StockResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * La bandeja de salida hacia el centro (docs/v2/backend.md 4.21). Los disparadores de V31 anotan en evento_salida qué
 * fila cambió, en la misma transacción que el cambio. Aquí se leen esas anotaciones y se arma lo que se envía: el
 * estado ACTUAL de cada fila, tal como lo dan las vistas del esquema «analitica» (nada sensible sale de la sede).
 * Como se envía el estado y no el cambio, repetir un envío o juntar varios cambios de la misma fila da lo mismo.
 */
@Component
public class BandejaDeSalida {

    private static final Logger log = LoggerFactory.getLogger(BandejaDeSalida.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /** Las tablas que se envían, en el orden de la carga inicial. Cada una es una vista de «analitica» con id. */
    static final List<String> TABLAS = List.of("estacion", "usuario", "operador", "terminal", "turno", "producto", "isla",
            "surtidor", "manguera", "serie_comprobante", "tanque", "turno_caja", "venta", "comprobante");

    /** La venta viaja entera: con sus detalles, sus pagos y los despachos de sus detalles. */
    private static final String VENTA = """
            SELECT (to_jsonb(v) || jsonb_build_object(
                'detalles', COALESCE((SELECT jsonb_agg(to_jsonb(d)) FROM analitica.venta_detalle d
                                      WHERE d.venta_id = v.id), '[]'::jsonb),
                'pagos', COALESCE((SELECT jsonb_agg(to_jsonb(p)) FROM analitica.pago_venta p
                                   WHERE p.venta_id = v.id), '[]'::jsonb),
                'despachos', COALESCE((SELECT jsonb_agg(to_jsonb(x)) FROM analitica.despacho x
                                       WHERE x.id IN (SELECT d.despacho_id FROM analitica.venta_detalle d
                                                      WHERE d.venta_id = v.id)), '[]'::jsonb)))::text
            FROM analitica.venta v WHERE v.id = ?""";

    /** Una fila lista para enviar. Sin datos: borrada. */
    public record Fila(String tabla, long id, boolean borrada, JsonNode datos) {
    }

    /** Las filas de un lote y los eventos que cubren (para marcarlos enviados si el centro las recibe). */
    public record Leido(List<Long> eventos, List<Fila> filas) {
        public boolean vacio() {
            return eventos.isEmpty();
        }
    }

    private final JdbcTemplate jdbc;
    private final StockService stock;
    /** El último stock enviado de cada tanque: solo se vuelve a anotar el que cambió. */
    private final Map<Integer, BigDecimal> stockEnviado = new HashMap<>();

    public BandejaDeSalida(JdbcTemplate jdbc, StockService stock) {
        this.jdbc = jdbc;
        this.stock = stock;
    }

    /**
     * Enciende los disparadores y, la primera vez, anota todo lo que ya existía (la carga inicial). Todo en una
     * transacción: lo que cambie mientras tanto lo anotan los disparadores al confirmar.
     */
    @Transactional
    public void activar() {
        jdbc.update("UPDATE sincronizacion_central SET activa = true WHERE id = 1 AND NOT activa");
        Boolean falta = jdbc.queryForObject("SELECT carga_inicial_en IS NULL FROM sincronizacion_central WHERE id = 1"
                + " FOR UPDATE", Boolean.class);
        if (!Boolean.TRUE.equals(falta)) {
            return;
        }
        int anotadas = 0;
        for (String tabla : TABLAS) {
            anotadas += jdbc.update("INSERT INTO evento_salida (tabla, fila_id) SELECT ?, id FROM analitica." + tabla
                    + " ORDER BY id", tabla);
        }
        jdbc.update("UPDATE sincronizacion_central SET carga_inicial_en = now() WHERE id = 1");
        log.info("Sincronización con el centro activada: {} filas anotadas para la carga inicial", anotadas);
    }

    /**
     * Sin centro: apaga los disparadores y descarta lo anotado. Si un día se configura un centro, la carga inicial
     * vuelve a enviar todo, así que no se pierde nada.
     */
    @Transactional
    public void apagar() {
        if (jdbc.update("UPDATE sincronizacion_central SET activa = false, carga_inicial_en = NULL WHERE id = 1"
                + " AND (activa OR carga_inicial_en IS NOT NULL)") > 0) {
            jdbc.update("DELETE FROM evento_salida");
            log.info("Sincronización con el centro apagada: esta instalación no tiene centro configurado");
        }
    }

    public int pendientes() {
        return jdbc.queryForObject("SELECT count(*) FROM evento_salida WHERE enviado_en IS NULL", Integer.class);
    }

    /** Hasta {@code maximo} eventos pendientes, los más viejos primero, juntando los que tocan la misma fila. */
    @Transactional(readOnly = true)
    public Leido leer(int maximo) {
        List<Long> eventos = new ArrayList<>();
        Map<String, long[]> filas = new LinkedHashMap<>();   // tabla:id → {id, borrada según el último evento}
        jdbc.query("SELECT id, tabla, fila_id, borrada FROM evento_salida WHERE enviado_en IS NULL ORDER BY id LIMIT ?",
                rs -> {
                    eventos.add(rs.getLong("id"));
                    filas.put(rs.getString("tabla") + ":" + rs.getLong("fila_id"),
                            new long[] {rs.getLong("fila_id"), rs.getBoolean("borrada") ? 1 : 0});
                }, maximo);
        List<Fila> listas = new ArrayList<>();
        for (var fila : filas.entrySet()) {
            String tabla = fila.getKey().substring(0, fila.getKey().indexOf(':'));
            long id = fila.getValue()[0];
            if (!TABLAS.contains(tabla)) {
                continue;   // anotada por una versión más nueva de la base: esta API no sabe enviarla
            }
            JsonNode datos = fila.getValue()[1] == 1 ? null : datos(tabla, id);
            // sin datos: se borró (o se anotó y se borró después)
            listas.add(new Fila(tabla, id, datos == null, datos));
        }
        return new Leido(eventos, listas);
    }

    /** El centro recibió el lote: sus eventos quedan enviados y el número de lote avanza. */
    @Transactional
    public void marcarEnviados(List<Long> eventos, long lote) {
        if (!eventos.isEmpty()) {
            jdbc.update("UPDATE evento_salida SET enviado_en = now() WHERE id = ANY (?)",
                    ps -> ps.setArray(1, ps.getConnection().createArrayOf("bigint", eventos.toArray())));
        }
        jdbc.update("UPDATE sincronizacion_central SET lote = ?, ultimo_envio_en = now() WHERE id = 1", lote);
    }

    public long siguienteLote() {
        return jdbc.queryForObject("SELECT lote + 1 FROM sincronizacion_central WHERE id = 1", Long.class);
    }

    /**
     * El stock de un tanque no es una columna: sale de las recepciones y los despachos. Se calcula y se anota el
     * tanque cuyo stock cambió desde el último envío. Devuelve cuántos anotó.
     */
    @Transactional
    public int anotarStockQueCambio() {
        int anotados = 0;
        for (StockResponse tanque : stock.listar(false, null)) {
            BigDecimal antes = stockEnviado.get(tanque.tanqueId());
            if (antes == null || tanque.stockGal() == null || antes.compareTo(tanque.stockGal()) != 0) {
                jdbc.update("INSERT INTO evento_salida (tabla, fila_id) VALUES ('tanque', ?)", tanque.tanqueId());
                stockEnviado.put(tanque.tanqueId(), tanque.stockGal() == null ? BigDecimal.ZERO : tanque.stockGal());
                anotados++;
            }
        }
        return anotados;
    }

    /** Borra los eventos enviados hace más de {@code antiguedad}. */
    @Transactional
    public int purgar(Duration antiguedad) {
        return jdbc.update("DELETE FROM evento_salida WHERE enviado_en < now() - make_interval(secs => ?)",
                (double) antiguedad.toSeconds());
    }

    private JsonNode datos(String tabla, long id) {
        String sql = "venta".equals(tabla) ? VENTA
                : "SELECT to_jsonb(t)::text FROM analitica." + tabla + " t WHERE t.id = ?";
        List<String> filas = jdbc.queryForList(sql, String.class, id);
        if (filas.isEmpty() || filas.getFirst() == null) {
            return null;
        }
        ObjectNode datos = (ObjectNode) JSON.readTree(filas.getFirst());
        if ("tanque".equals(tabla)) {
            StockResponse actual = stock.calcularStock((int) id);
            datos.put("stock_gal", actual.stockGal());
            datos.put("porcentaje", actual.porcentaje());
            datos.put("nivel", actual.nivel());
            datos.put("stock_en", Fechas.ahora().toString());
        }
        return datos;
    }
}
