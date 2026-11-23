package pe.edu.tecsup.grifo.credito.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import pe.edu.tecsup.grifo.credito.UnidadCliente;
import pe.edu.tecsup.grifo.producto.Producto;

/** Líneas de crédito de las empresas clientes (docs/v2/backend.md 4.15). */
public final class CreditoDtos {

    private CreditoDtos() {
    }

    /** productos vacío o null: puede cargar cualquier combustible. Los topes son opcionales. */
    public record UnidadRequest(
            @NotBlank(message = "La placa es obligatoria")
            String placa,

            @Size(max = 100, message = "La descripción admite hasta 100 caracteres")
            String descripcion,

            @DecimalMin(value = "0.01", message = "El tope por carga debe ser mayor que cero")
            BigDecimal topePorCarga,

            @DecimalMin(value = "0.01", message = "El tope por día debe ser mayor que cero")
            BigDecimal topePorDia,

            List<Integer> productos,

            Boolean activa) {
    }

    public record UnidadResponse(Integer id, String placa, String descripcion, boolean activa, BigDecimal topePorCarga,
            BigDecimal topePorDia, List<Integer> productos, List<String> productosNombres) {

        public static UnidadResponse de(UnidadCliente u) {
            List<Producto> permitidos = u.getProductos().stream().sorted(Comparator.comparing(Producto::getId))
                    .toList();
            return new UnidadResponse(u.getId(), u.getPlaca(), u.getDescripcion(), u.estaActiva(), u.getTopePorCarga(),
                    u.getTopePorDia(), permitidos.stream().map(Producto::getId).toList(),
                    permitidos.stream().map(Producto::getNombre).toList());
        }
    }

    /** Un mes de la línea: cargado (consumos − anulaciones + saldo inicial), pagado y pendiente. */
    public record PeriodoCredito(LocalDate mes, BigDecimal cargado, BigDecimal pagado, BigDecimal pendiente,
            String estado) {
    }

    @Schema(name = "PagoDeCreditoRequest")
    public record PagoRequest(
            @NotNull(message = "Indica el monto")
            @DecimalMin(value = "0.01", message = "El monto debe ser mayor que cero")
            @Digits(integer = 10, fraction = 2, message = "El monto admite hasta 2 decimales")
            BigDecimal monto,

            @NotBlank(message = "Indica el medio de pago")
            @Pattern(regexp = "EFECTIVO|TARJETA|TRANSFERENCIA|BILLETERA|DEPOSITO",
                    message = "El medio de pago debe ser EFECTIVO, TARJETA, TRANSFERENCIA, BILLETERA o DEPOSITO")
            String medio,

            @Size(max = 50, message = "La referencia admite hasta 50 caracteres")
            String referencia,

            @Size(max = 200, message = "La observación admite hasta 200 caracteres")
            String observacion,

            /** Opcional: el mismo uuid otra vez (doble envío del formulario) devuelve el pago ya registrado. */
            UUID uuid) {
    }

    public record DevolucionRegistro(
            @NotBlank(message = "Indica el medio de pago")
            @Pattern(regexp = "EFECTIVO|TARJETA|TRANSFERENCIA|BILLETERA|DEPOSITO",
                    message = "El medio de pago debe ser EFECTIVO, TARJETA, TRANSFERENCIA, BILLETERA o DEPOSITO")
            String medio,

            @Size(max = 50, message = "La referencia admite hasta 50 caracteres")
            String referencia) {
    }

    /** estado o limite (o ambos), siempre con motivo. */
    public record LineaRequest(
            @Pattern(regexp = "ACTIVA|SUSPENDIDA|DESHABILITADA", message = "El estado debe ser ACTIVA, SUSPENDIDA o DESHABILITADA")
            String estado,

            @DecimalMin(value = "0.00", message = "El límite no puede ser negativo")
            @Digits(integer = 10, fraction = 2, message = "El límite admite hasta 2 decimales")
            BigDecimal limite,

            @NotBlank(message = "Indica el motivo")
            @Size(max = 200, message = "El motivo admite hasta 200 caracteres")
            String motivo) {
    }

    public record HistorialResponse(String estadoAnterior, String estadoNuevo, BigDecimal limiteAnterior,
            BigDecimal limiteNuevo, String motivo, boolean porSistema, Integer usuarioId, OffsetDateTime en) {
    }

    public record LineaResponse(BigDecimal limite, BigDecimal deuda, BigDecimal disponible, String estado, String motivo,
            boolean porSistema, OffsetDateTime desde, List<HistorialResponse> historial) {
    }

    public record MotivoRequest(
            @NotBlank(message = "Indica el motivo")
            @Size(max = 200, message = "El motivo admite hasta 200 caracteres")
            String motivo) {
    }

    public record Aplicacion(LocalDate mes, BigDecimal monto) {
    }

    public record AdjuntoResponse(Integer id, String nombre, String tipoContenido, int tamano, OffsetDateTime subidoEn) {
    }

    public record PagoCreditoResponse(Integer id, OffsetDateTime fecha, BigDecimal monto, String medio,
            String referencia, String observacion, boolean anulado, String anuladoMotivo, List<AdjuntoResponse> adjuntos,
            List<Aplicacion> aplicado, BigDecimal aplicadoAlMes) {

        /** El mismo pago con lo aplicado a un mes del estado de cuenta (null en las demás respuestas). */
        public PagoCreditoResponse conAplicadoAlMes(BigDecimal monto) {
            return new PagoCreditoResponse(id, fecha, this.monto, medio, referencia, observacion, anulado, anuladoMotivo,
                    adjuntos, aplicado, monto);
        }
    }

    public record DevolucionResponse(Integer id, Long ventaId, String comprobante, BigDecimal monto, String estado,
            OffsetDateTime creadaEn, String medio, String referencia, OffsetDateTime devueltaEn,
            List<AdjuntoResponse> adjuntos) {
    }

    /** Una venta a crédito del mes, con su comprobante, la placa y el kilometraje. */
    public record CargoCredito(Long ventaId, OffsetDateTime fechaHora, String comprobante, String estadoSunat,
            String placa, Integer kilometraje, String combustibles, BigDecimal monto, boolean anulada) {
    }

    public record EstadoDeCuenta(LocalDate mes, String estado, BigDecimal cargado, BigDecimal pagado,
            BigDecimal pendiente, BigDecimal deudaTotal, BigDecimal disponible, List<CargoCredito> cargos,
            List<PagoCreditoResponse> pagos, List<DevolucionResponse> devoluciones) {
    }
}
