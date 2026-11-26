package pe.edu.tecsup.grifo.central.consolidado;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/**
 * Lo que una celda envía de lo que pasó en su sede (contrato versión 1; solo crece). Cada fila es el estado actual de
 * un registro: recibirla dos veces deja lo mismo.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record Lote(Integer version, Long lote, @NotNull @Size(max = 2000) List<Fila> filas) {

    /** {@code datos}: las columnas de la fila, como las da la vista del esquema «analitica» de la sede. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Fila(String tabla, Long id, Boolean borrada, JsonNode datos) {
    }

    public record Recibido(int version, int recibidas, int ignoradas) {
    }

    public record Sincronizacion(Long ultimoLote, OffsetDateTime ultimoLoteEn, long filasRecibidas,
            Integer pendientesDeEnvio, Map<String, Long> filas) {
    }
}
