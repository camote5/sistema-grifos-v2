package pe.edu.tecsup.grifo.credito.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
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
}
