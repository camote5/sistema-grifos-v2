package pe.edu.tecsup.grifo.lectura.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import pe.edu.tecsup.grifo.lectura.LecturaContometro;

/** Peticiones y respuesta de GRIFO-32. */
public final class LecturaDtos {

    private LecturaDtos() {
    }

    /** Apertura del turno: la lectura que marca el contómetro al empezar. */
    public record AperturaRequest(
            @NotNull(message = "La manguera es obligatoria")
            Integer mangueraId,

            @NotNull(message = "La fecha es obligatoria")
            LocalDate fecha,

            @NotNull(message = "El turno es obligatorio")
            Short turnoId,

            @NotNull(message = "La lectura inicial es obligatoria")
            @DecimalMin(value = "0", message = "La lectura no puede ser negativa")
            @Digits(integer = 11, fraction = 3, message = "La lectura admite hasta 11 enteros y 3 decimales")
            BigDecimal lecturaInicial) {
    }

    /** Cierre del turno: la lectura que marca el contómetro al terminar. */
    public record CierreRequest(
            @NotNull(message = "La lectura final es obligatoria")
            @DecimalMin(value = "0", message = "La lectura no puede ser negativa")
            @Digits(integer = 11, fraction = 3, message = "La lectura admite hasta 11 enteros y 3 decimales")
            BigDecimal lecturaFinal) {
    }

    /** galonesDespachados es null mientras la lectura sigue abierta. */
    public record LecturaResponse(Integer id, LocalDate fecha, Short turnoId, String turno, Integer mangueraId,
            Short mangueraNumero, String surtidor, String isla, String producto, BigDecimal lecturaInicial,
            BigDecimal lecturaFinal, BigDecimal galonesDespachados, boolean cerrada, Integer registradoPor) {

        public static LecturaResponse de(LecturaContometro l) {
            var manguera = l.getManguera();
            var surtidor = manguera.getSurtidor();
            return new LecturaResponse(l.getId(), l.getFecha(), l.getTurno().getId(), l.getTurno().getNombre(),
                    manguera.getId(), manguera.getNumero(), surtidor.getCodigo(), surtidor.getIsla().getCodigo(),
                    manguera.getTanque().getProducto().getNombre(), l.getLecturaInicial(), l.getLecturaFinal(),
                    l.galonesDespachados(), l.estaCerrada(), l.getRegistradoPor());
        }
    }
}
