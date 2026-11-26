package pe.edu.tecsup.grifo.precios.web;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import pe.edu.tecsup.grifo.precios.calculo.Parametro;

public record ParametroPeticion(
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") @Digits(integer = 8, fraction = 2, message = "admite hasta 2 decimales") BigDecimal flete,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") @Digits(integer = 8, fraction = 2, message = "admite hasta 2 decimales") BigDecimal margen,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") @Digits(integer = 8, fraction = 2, message = "admite hasta 2 decimales") BigDecimal margenMinimo,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", inclusive = false, message = "debe ser mayor que cero")
        @DecimalMax(value = "10", message = "no puede pasar de 10") @Digits(integer = 2, fraction = 2, message = "admite hasta 2 decimales") BigDecimal redondeo,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") @Digits(integer = 8, fraction = 2, message = "admite hasta 2 decimales") BigDecimal maxCambio,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") @Digits(integer = 8, fraction = 2, message = "admite hasta 2 decimales") BigDecimal maxCambioDia,
        @NotNull(message = "es obligatorio") @DecimalMin(value = "0", message = "no puede ser negativo")
        @DecimalMax(value = "100", message = "no puede pasar de 100") @Digits(integer = 3, fraction = 2, message = "admite hasta 2 decimales") BigDecimal maxSaltoLista) {

    Parametro aParametro() {
        return new Parametro(flete, margen, margenMinimo, redondeo, maxCambio, maxCambioDia, maxSaltoLista);
    }
}
