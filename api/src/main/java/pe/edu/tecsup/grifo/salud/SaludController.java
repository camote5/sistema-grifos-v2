package pe.edu.tecsup.grifo.salud;

import java.time.OffsetDateTime;
import java.util.Map;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Endpoint de salud de la API (GRIFO-13). Confirma que el servicio responde y
 * que la base de datos con el modelo de GRIFO-12 está accesible.
 */
@RestController
@RequestMapping("/api/salud")
public class SaludController {

    private final DataSource dataSource;
    private final String aplicacion;

    public SaludController(DataSource dataSource, @Value("${spring.application.name}") String aplicacion) {
        this.dataSource = dataSource;
        this.aplicacion = aplicacion;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> salud() {
        try (Connection conexion = dataSource.getConnection()) {
            var metadatos = conexion.getMetaData();
            int tablas = contarTablas(conexion);
            return ResponseEntity.ok(Map.of(
                    "estado", "OK",
                    "aplicacion", aplicacion,
                    "baseDeDatos", metadatos.getDatabaseProductName() + " " + metadatos.getDatabaseProductVersion(),
                    "tablas", tablas,
                    "momento", OffsetDateTime.now().toString()));
        } catch (SQLException e) {
            return ResponseEntity.status(503).body(Map.of(
                    "estado", "SIN_BASE_DE_DATOS",
                    "aplicacion", aplicacion,
                    "detalle", String.valueOf(e.getMessage()),
                    "momento", OffsetDateTime.now().toString()));
        }
    }

    private int contarTablas(Connection conexion) throws SQLException {
        String sql = "select count(*) from information_schema.tables "
                + "where table_schema = 'public' and table_name not like 'flyway%'";
        try (var sentencia = conexion.prepareStatement(sql); var resultado = sentencia.executeQuery()) {
            return resultado.next() ? resultado.getInt(1) : 0;
        }
    }
}
