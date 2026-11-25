package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import pe.edu.tecsup.grifo.precios.calculo.Parametro;

public record ParametroPeticion(
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") BigDecimal flete,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") BigDecimal margen,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") BigDecimal margenMinimo,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", inclusive = false, message = "debe ser mayor que cero")
        @DecimalMax(value = "10", message = "no puede pasar de 10") BigDecimal redondeo,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") BigDecimal maxCambio,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") BigDecimal maxCambioDia,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") BigDecimal maxSaltoLista) {

    Parametro aParametro() {
        return new Parametro(flete, margen, margenMinimo, redondeo, maxCambio, maxCambioDia, maxSaltoLista);
    }
}
