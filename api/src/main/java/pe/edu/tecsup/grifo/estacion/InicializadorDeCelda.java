package pe.edu.tecsup.grifo.estacion;

import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Al arrancar en modo celda, deja la base como la de SU sede (docs/v2/backend.md 4.19). Una base nueva trae la estación
 * E01 con las series de la 1: aquí pasa a llamarse como la sede y toma sus series. Nunca cambia el código de una
 * estación con movimientos ni una serie que ya emitió: en ese caso la API no arranca y dice por qué.
 */
@Component
public class InicializadorDeCelda implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(InicializadorDeCelda.class);

    private final ModoCelda celda;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaccion;

    public InicializadorDeCelda(ModoCelda celda, JdbcTemplate jdbc, PlatformTransactionManager tx) {
        this.celda = celda;
        this.jdbc = jdbc;
        this.transaccion = new TransactionTemplate(tx);
    }

    @Override
    public void run(ApplicationArguments args) {
        adoptar();
    }

    /** Todo o nada: si algo impide adoptar la base, no se cambia ningún dato. */
    public void adoptar() {
        if (!celda.activo()) {
            return;
        }
        transaccion.executeWithoutResult(estado -> {
            List<Map<String, Object>> estaciones = jdbc.queryForList("SELECT id, codigo FROM estacion ORDER BY id");
            if (estaciones.size() != 1) {
                throw new IllegalStateException("Esta base tiene " + estaciones.size() + " estaciones ("
                        + String.join(", ", estaciones.stream().map(e -> (String) e.get("codigo")).toList())
                        + "): una celda admite una sola. Retira las demás antes de definir GRIFO_SEDE_CODIGO");
            }
            Number id = (Number) estaciones.get(0).get("id");
            String actual = (String) estaciones.get(0).get("codigo");
            boolean conMovimientos = tieneMovimientos();
            if (!actual.equals(celda.codigo())) {
                if (conMovimientos) {
                    throw new IllegalStateException("La estación " + actual + " ya tiene movimientos: no puede pasar a"
                            + " ser " + celda.codigo());
                }
                jdbc.update("UPDATE estacion SET codigo = ? WHERE id = ?", celda.codigo(), id);
                // Si la base arrancó antes con el otro código, pudo copiar de ms-precios los precios de ESA sede: se
                // descartan y el cursor vuelve a cero, para que la celda pida los suyos (si no, los tomaría por más nuevos).
                int ajenos = jdbc.update("DELETE FROM precio_producto WHERE estacion_id IS NOT NULL");
                jdbc.update("UPDATE sincronizacion_precios SET version = 0 WHERE id = 1");
                log.info("Modo celda: la estación {} de esta base pasa a ser {} ({} precios por estación descartados)",
                        actual, celda.codigo(), ajenos);
            }
            if (!conMovimientos) {
                // nombre, dirección y anexo solo se ponen en una base sin operar: después manda lo que edite el administrador
                jdbc.update("UPDATE estacion SET nombre = coalesce(?, nombre), direccion = coalesce(?, direccion),"
                        + " codigo_sunat = coalesce(?, codigo_sunat) WHERE id = ?", celda.nombre().orElse(null),
                        celda.direccion().orElse(null), celda.anexo().orElse(null), id);
            }
            celda.serie().ifPresent(n -> asignarSeries(id, n));
        });
    }

    private boolean tieneMovimientos() {
        return jdbc.queryForObject("SELECT (SELECT count(*) FROM turno_caja) + (SELECT count(*) FROM venta)"
                + " + (SELECT count(*) FROM comprobante)", Long.class) > 0;
    }

    /** Las series de la sede n: F00n, B00n, FC0n y BC0n (como EstacionService.crearSeries). */
    private void asignarSeries(Number estacionId, int n) {
        List<Map<String, Object>> actuales = jdbc.queryForList("SELECT s.id, s.tipo, btrim(s.serie) AS serie,"
                + " s.ultimo_numero, (SELECT count(*) FROM comprobante c WHERE c.serie_id = s.id) AS usos"
                + " FROM serie_comprobante s WHERE s.estacion_id = ? AND s.activa ORDER BY s.id", estacionId);
        // primero se comprueba todo y después se cambia: si una serie ya emitió, no se toca ninguna
        List<Map<String, Object>> porCambiar = actuales.stream()
                .filter(s -> !serieDe((String) s.get("tipo"), (String) s.get("serie"), n).equals(s.get("serie")))
                .toList();
        for (Map<String, Object> s : porCambiar) {
            if (((Number) s.get("ultimo_numero")).longValue() > 0 || ((Number) s.get("usos")).longValue() > 0) {
                throw new IllegalStateException("La serie " + s.get("serie") + " ya emitió comprobantes: no se puede"
                        + " cambiar a " + serieDe((String) s.get("tipo"), (String) s.get("serie"), n));
            }
        }
        for (Map<String, Object> s : porCambiar) {
            String nueva = serieDe((String) s.get("tipo"), (String) s.get("serie"), n);
            jdbc.update("UPDATE serie_comprobante SET serie = ? WHERE id = ?", nueva, s.get("id"));
            log.info("Modo celda: la serie {} pasa a ser {}", s.get("serie"), nueva);
        }
    }

    private static String serieDe(String tipo, String actual, int n) {
        return switch (tipo.trim()) {
            case "01" -> String.format("F%03d", n);
            case "03" -> String.format("B%03d", n);
            default -> String.format("%sC%02d", actual.charAt(0), n);  // 07: nota de crédito de factura o de boleta
        };
    }
}
