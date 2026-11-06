package pe.edu.tecsup.grifo.cliente.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import pe.edu.tecsup.grifo.cliente.Cliente;

/** Clientes con crédito (v2). */
public final class ClienteDtos {

    private ClienteDtos() {
    }

    public record ClienteRequest(
            @NotBlank(message = "El RUC es obligatorio")
            @Pattern(regexp = "^\\d{11}$", message = "El RUC tiene 11 dígitos")
            String ruc,

            /** Se ignora: la razón social sale de SUNAT. Se acepta para no romper a quien aún la envía. */
            @Size(max = 150, message = "La razón social admite hasta 150 caracteres")
            String razonSocial,

            @Size(max = 200, message = "La dirección admite hasta 200 caracteres")
            String direccion,

            @Size(max = 15, message = "El teléfono admite hasta 15 caracteres")
            String telefono,

            @Email(message = "El correo no tiene un formato válido")
            @Size(max = 120)
            String email,

            @NotNull(message = "El límite de crédito es obligatorio")
            @DecimalMin(value = "0", message = "El límite de crédito no puede ser negativo")
            @Digits(integer = 10, fraction = 2, message = "El límite admite hasta 10 enteros y 2 decimales")
            BigDecimal limiteCredito) {
    }

    public record ClienteActualizacion(
            @NotBlank(message = "La razón social es obligatoria")
            @Size(max = 150, message = "La razón social admite hasta 150 caracteres")
            String razonSocial,

            @Size(max = 200, message = "La dirección admite hasta 200 caracteres")
            String direccion,

            @Size(max = 15, message = "El teléfono admite hasta 15 caracteres")
            String telefono,

            @Email(message = "El correo no tiene un formato válido")
            @Size(max = 120)
            String email,

            @NotNull(message = "El límite de crédito es obligatorio")
            @DecimalMin(value = "0", message = "El límite de crédito no puede ser negativo")
            @Digits(integer = 10, fraction = 2, message = "El límite admite hasta 10 enteros y 2 decimales")
            BigDecimal limiteCredito,

            @NotNull(message = "Indica si el cliente está activo")
            Boolean activo) {
    }

    /**
     * Lo que se sabe de un documento al escribirlo en la terminal. valido: formato correcto, existe
     * y, si es RUC, está ACTIVO. fuente: CLIENTE (registrado, con crédito), RENIEC o SUNAT (verificado)
     * o null. verificacion: VERIFICADO, NO_EXISTE, SIN_SERVICIO o NO_APLICA (carné, pasaporte).
     * mensaje: aviso para el operador (inexistente, de baja, NO HABIDO, sin conexión).
     */
    public record DocumentoConsultado(String tipoDocumento, String numero, boolean valido, String nombre,
            String direccion, String fuente, Integer clienteCreditoId, BigDecimal creditoDisponible,
            String verificacion, String estadoSunat, String condicionSunat, String mensaje, String lineaEstado,
            String lineaMotivo, List<UnidadVenta> unidades) {
    }

    /** Una unidad del padrón que la terminal ofrece al vender (solo las activas). */
    public record UnidadVenta(Integer id, String placa, String descripcion) {
    }

    public record ClienteResponse(Integer id, String ruc, String razonSocial, String direccion, String telefono,
            String email, BigDecimal limiteCredito, BigDecimal saldoPendiente, BigDecimal disponible, boolean activo,
            String estadoLinea) {

        public static ClienteResponse de(Cliente c) {
            return new ClienteResponse(c.getId(), c.getRuc(), c.getRazonSocial(), c.getDireccion(), c.getTelefono(),
                    c.getEmail(), c.getLimiteCredito(), c.getSaldoPendiente(), c.disponible().max(BigDecimal.ZERO),
                    c.estaActivo(), c.getEstadoLinea());
        }
    }
}
