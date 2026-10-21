package com.tecsup.grifo.movil.datos

import com.google.gson.JsonParser
import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.BloqueoRequest
import com.tecsup.grifo.movil.datos.remoto.EstacionEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.MonitoreoApi
import com.tecsup.grifo.movil.datos.remoto.PrecioRequest
import com.tecsup.grifo.movil.datos.remoto.ProductoDto
import com.tecsup.grifo.movil.datos.remoto.ResumenEjecutivoDto
import java.io.IOException
import java.math.BigDecimal
import retrofit2.HttpException

/** Por qué falló una consulta o un cambio. REGLA trae el mensaje de la API para mostrarlo. */
enum class ErrorCarga { SIN_CONEXION, SESION_VENCIDA, REGLA, DESCONOCIDO }

sealed interface Resultado<out T> {
    data class Exito<T>(val dato: T) : Resultado<T>
    data class Fallo(val error: ErrorCarga, val mensaje: String? = null) : Resultado<Nothing>
}

/** Una estación con el precio vigente de cada combustible, para el monitor de estación. */
data class EstacionConPrecios(val estacion: EstacionEnVivoDto, val precios: Map<String, ProductoDto>)

/**
 * Monitoreo y control remoto de las estaciones (app del dueño). Si la API responde 401, la
 * sesión ya no vale: se borra del dispositivo y la app vuelve al inicio de sesión.
 */
class MonitoreoRepository(private val api: MonitoreoApi, private val almacen: AlmacenSesion) {

    suspend fun resumen(): Resultado<ResumenEjecutivoDto> = llamar { api.resumen() }

    suspend fun estacion(id: Int): Resultado<EstacionConPrecios> = llamar {
        val estacion = api.estacion(id)
        val precios = api.combustibles().associateBy { it.nombre }
        EstacionConPrecios(estacion, precios)
    }

    suspend fun cambiarPrecio(productoId: Int, precio: BigDecimal): Resultado<ProductoDto> =
        llamar { api.cambiarPrecio(productoId, PrecioRequest(precio)) }

    suspend fun cambiarBloqueo(estacionId: Int, bloquear: Boolean, motivo: String?): Resultado<Unit> =
        llamar { api.bloqueo(estacionId, BloqueoRequest(bloquear, motivo)); Unit }

    private suspend fun <T> llamar(accion: suspend () -> T): Resultado<T> = try {
        Resultado.Exito(accion())
    } catch (error: HttpException) {
        when (error.code()) {
            401 -> {
                almacen.borrar()
                Resultado.Fallo(ErrorCarga.SESION_VENCIDA)
            }
            403, 409, 422 -> Resultado.Fallo(ErrorCarga.REGLA, detalle(error))
            else -> Resultado.Fallo(ErrorCarga.DESCONOCIDO)
        }
    } catch (error: IOException) {
        Resultado.Fallo(ErrorCarga.SIN_CONEXION)
    }

    /** El campo detail del error RFC 9457 de la API. */
    private fun detalle(error: HttpException): String? = try {
        error.response()?.errorBody()?.string()?.let { JsonParser.parseString(it).asJsonObject.get("detail")?.asString }
    } catch (e: Exception) {
        null
    }
}
