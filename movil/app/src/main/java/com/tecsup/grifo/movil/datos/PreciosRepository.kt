package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.ProductosApi
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioHistorialDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioPorEstacionDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioDeEmergenciaDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioDeEmergenciaRequest
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDto
import java.math.BigDecimal

/** Precios de los combustibles: por estación, su historial y el cambio de precio. */
class PreciosRepository(
    private val api: ProductosApi,
    private val almacen: AlmacenSesion,
    private val control: ControlDeSesion = ControlDeSesion(),
) {

    suspend fun productos(): Resultado<List<ProductoDto>> = llamarApi(almacen, control) { api.combustibles() }

    suspend fun preciosPorEstacion(productoId: Int): Resultado<List<PrecioPorEstacionDto>> =
        llamarApi(almacen, control) { api.preciosPorEstacion(productoId) }

    /** Del más reciente al más antiguo. Sin estacionId, el de toda la empresa. */
    suspend fun historial(productoId: Int, estacionId: Int?): Resultado<List<PrecioHistorialDto>> =
        llamarApi(almacen, control) { api.historial(productoId, estacionId) }

    /**
     * El dueño fija el precio de un combustible en una sede. Un 409 con Fallo.confirmacion no es un rechazo: falta
     * confirmar el salto (CONFIRMAR) o escribir el precio otra vez (REPETIR); el mensaje llega en Fallo.mensaje.
     */
    suspend fun fijarPrecio(sede: String, clave: String, precio: BigDecimal, motivo: String, confirmado: Boolean,
        precioRepetido: BigDecimal?): Resultado<PrecioDeEmergenciaDto> =
        llamarApi(almacen, control) {
            api.fijarPrecio(PrecioDeEmergenciaRequest(sede, clave, precio, motivo, confirmado.takeIf { it }, precioRepetido))
        }
}
