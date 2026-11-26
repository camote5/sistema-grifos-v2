package pe.edu.tecsup.grifo.central.sede;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;

/** Lo que entra y sale por HTTP sobre las sedes, las órdenes y el latido. */
public final class Dtos {

    private Dtos() {
    }

    public record SedeNueva(
            @NotBlank @Pattern(regexp = "\\s*[A-Za-z][A-Za-z0-9]{1,9}\\s*", message = "debe ser una letra seguida de letras o números, sin espacios") String codigo,
            @NotBlank @Size(max = 120) String nombre,
            @Size(max = 200) String direccion,
            @Pattern(regexp = "\\d{4}", message = "debe tener 4 dígitos") String anexo,
            @Min(1) @Max(99) Integer numeroSerie,
            @Size(max = 200) String urlPublica) {
    }

    public record SedeCambio(
            @Size(max = 120) String nombre,
            @Size(max = 200) String direccion,
            @Pattern(regexp = "\\d{4}", message = "debe tener 4 dígitos") String anexo,
            @Size(max = 200) String urlPublica,
            Boolean activa) {
    }

    /** {@code id}: el número de la sede; la analítica del centro lo recibe en {@code estacionId}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SedeDto(short id, String codigo, String nombre, String direccion, String anexo, int numeroSerie,
            List<String> series, String urlPublica, boolean activa, boolean bloqueada, String bloqueoMotivo,
            boolean enLinea, OffsetDateTime ultimoLatido, String versionApi, OffsetDateTime ultimaVentaEn,
            Integer pendientesDeEnvio, Boolean bloqueadaInformada, long ordenesPendientes, List<String> alertas) {
    }

    /** La clave de la celda: solo aparece aquí, al registrar la sede o al renovarla. */
    public record SedeConClave(SedeDto sede, String clave) {
    }

    public record Bloqueo(@NotNull Boolean bloquear, @Size(max = 200) String motivo) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OrdenDto(Long id, String tipo, String motivo, OffsetDateTime creadaEn, String creadaPor,
            OffsetDateTime entregadaEn, OffsetDateTime confirmadaEn, String resultado) {
    }

    /**
     * Lo que una celda envía cada 30 s (contrato versión 1). Solo crece: los campos que una versión más nueva agregue
     * se ignoran aquí, y los que falten valen null.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Latido(Integer version, String versionApi, OffsetDateTime ultimaVentaEn,
            Integer pendientesDeEnvio, Boolean bloqueada, Short numeroSerie, List<@Valid Confirmacion> confirmaciones) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Confirmacion(@NotNull Long orden, String resultado) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OrdenParaLaCelda(Long id, String tipo, String motivo, String creadaPor) {
    }

    public record SedeParaLaCelda(String codigo, int numeroSerie, boolean bloqueada) {
    }

    public record RespuestaAlLatido(int version, SedeParaLaCelda sede, List<OrdenParaLaCelda> ordenes) {
    }
}
