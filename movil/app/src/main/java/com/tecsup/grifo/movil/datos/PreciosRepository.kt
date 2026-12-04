package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.ProductosApi
import com.google.gson.JsonParseException
import com.tecsup.grifo.movil.datos.remoto.dto.CalculoDto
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

    /**
     * Los últimos cálculos de ms-precios de una sede (por su código), del más reciente al más antiguo. Un cuerpo
     * ilegible o vacío es un Fallo como cualquier otro: la pantalla dice «Propuesta no disponible» y sigue.
     */
    suspend fun calculos(sede: String, limite: Int = LIMITE_DE_CALCULOS): Resultado<List<CalculoDto>> = try {
        when (val r = llamarApi(almacen, control) { api.calculos(sede, limite) }) {
            is Resultado.Exito -> Resultado.Exito(r.dato.orEmpty().filterNotNull())
            is Resultado.Fallo -> r
        }
    } catch (error: JsonParseException) {
        Resultado.Fallo(ErrorCarga.DESCONOCIDO)
    } catch (error: IllegalStateException) {
        // Gson lanza IllegalStateException si llega un objeto donde se esperaba una lista.
        Resultado.Fallo(ErrorCarga.DESCONOCIDO)
    } catch (error: NullPointerException) {
        Resultado.Fallo(ErrorCarga.DESCONOCIDO)
    }

    companion object {
        /** Basta para cubrir varias listas de Petroperú de todos los combustibles de una sede. */
        const val LIMITE_DE_CALCULOS = 60
    }
}
