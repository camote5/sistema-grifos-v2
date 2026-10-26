package pe.edu.tecsup.grifo.estacion.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import pe.edu.tecsup.grifo.comun.Fechas;
import pe.edu.tecsup.grifo.estacion.Empresa;
import pe.edu.tecsup.grifo.estacion.Estacion;

/** Peticiones y respuestas de estaciones y empresa (v2). */
public final class EstacionDtos {

    private EstacionDtos() {
    }

    public record EstacionRequest(
            @NotBlank(message = "El código es obligatorio")
            @Size(max = 10, message = "El código admite hasta 10 caracteres")
            @Pattern(regexp = "^[A-Za-z0-9-]+$", message = "El código solo admite letras, números y guion")
            String codigo,

            @NotBlank(message = "El nombre es obligatorio")
            @Size(max = 80, message = "El nombre admite hasta 80 caracteres")
            String nombre,

            @NotBlank(message = "La dirección es obligatoria")
            @Size(max = 200, message = "La dirección admite hasta 200 caracteres")
            String direccion,

            @NotBlank(message = "El código de establecimiento SUNAT es obligatorio")
            @Pattern(regexp = "^\\d{4}$", message = "El código de establecimiento SUNAT tiene 4 dígitos")
            String codigoSunat,

            /** Islas con que nace la estación (V14), cada una con sus dos terminales. Por defecto, 6. */
            @Min(value = 1, message = "La estación tiene al menos 1 isla")
            @Max(value = 20, message = "La estación admite hasta 20 islas")
            Short cantidadIslas) {
    }

    public record EstacionActualizacion(
            @NotBlank(message = "El nombre es obligatorio")
            @Size(max = 80, message = "El nombre admite hasta 80 caracteres")
            String nombre,

            @NotBlank(message = "La dirección es obligatoria")
            @Size(max = 200, message = "La dirección admite hasta 200 caracteres")
            String direccion,

            @NotNull(message = "Indica si la estación está activa")
            Boolean activo) {
    }

    public record EstacionResponse(Short id, String codigo, String nombre, String direccion, String codigoSunat,
            boolean activo, boolean bloqueada, String bloqueoMotivo, OffsetDateTime bloqueadaEn) {

        public static EstacionResponse de(Estacion e) {
            return new EstacionResponse(e.getId(), e.getCodigo(), e.getNombre(), e.getDireccion(),
                    e.getCodigoSunat(), e.estaActiva(), e.estaBloqueada(), e.getBloqueoMotivo(),
                    Fechas.enPeru(e.getBloqueadaEn()));
        }
    }

    /** Bloquear exige el motivo; desbloquear no. */
    public record BloqueoRequest(
            @NotNull(message = "Indica si se bloquea o se desbloquea")
            Boolean bloquear,

            @Size(max = 200, message = "El motivo admite hasta 200 caracteres")
            String motivo) {
    }

    public record EmpresaRequest(
            @NotBlank(message = "El RUC es obligatorio")
            @Pattern(regexp = "^\\d{11}$", message = "El RUC tiene 11 dígitos")
            String ruc,

            @NotBlank(message = "La razón social es obligatoria")
            @Size(max = 150, message = "La razón social admite hasta 150 caracteres")
            String razonSocial,

            @Size(max = 100, message = "El nombre comercial admite hasta 100 caracteres")
            String nombreComercial,

            @NotBlank(message = "La dirección fiscal es obligatoria")
            @Size(max = 200, message = "La dirección fiscal admite hasta 200 caracteres")
            String direccionFiscal,

            @Pattern(regexp = "^\\d{6}$", message = "El ubigeo tiene 6 dígitos")
            String ubigeo) {
    }

    public record EmpresaResponse(String ruc, String razonSocial, String nombreComercial, String direccionFiscal,
            String ubigeo) {

        public static EmpresaResponse de(Empresa e) {
            return new EmpresaResponse(e.getRuc(), e.getRazonSocial(), e.getNombreComercial(),
                    e.getDireccionFiscal(), e.getUbigeo());
        }
    }
}
