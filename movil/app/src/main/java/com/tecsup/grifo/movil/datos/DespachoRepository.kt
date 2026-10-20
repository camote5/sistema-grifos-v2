package com.tecsup.grifo.movil.datos

import com.google.gson.JsonParser
import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.DespachoApi
import com.tecsup.grifo.movil.datos.remoto.DespachoDto
import com.tecsup.grifo.movil.datos.remoto.DespachoRequest
import java.io.IOException
import java.math.BigDecimal
import retrofit2.HttpException

/** Resultado de enviar un despacho. ReglaDeNegocio trae el mensaje que explica la API (422, 404). */
sealed interface ResultadoDespacho {
    data class Registrado(val despacho: DespachoDto) : ResultadoDespacho
    data class ReglaDeNegocio(val mensaje: String) : ResultadoDespacho
    data class Fallo(val error: ErrorCarga) : ResultadoDespacho
}

/**
 * Envío de despachos a la API (GRIFO-38). Cada despacho lleva un uuid generado en el dispositivo:
 * si la red falla, reenviar el mismo uuid es seguro porque la API no lo duplica. Guardarlos sin
 * señal y sincronizar después es GRIFO-39 y GRIFO-40.
 */
class DespachoRepository(private val api: DespachoApi, private val almacen: AlmacenSesion) {

    suspend fun registrar(uuid: String, mangueraId: Int, galones: BigDecimal): ResultadoDespacho = try {
        ResultadoDespacho.Registrado(api.registrar(DespachoRequest(uuid, mangueraId, galones)))
    } catch (error: HttpException) {
        when (error.code()) {
            401 -> {
                almacen.borrar()
                ResultadoDespacho.Fallo(ErrorCarga.SESION_VENCIDA)
            }
            in 400..499 -> detalleDe(error)?.let { ResultadoDespacho.ReglaDeNegocio(it) }
                ?: ResultadoDespacho.Fallo(ErrorCarga.DESCONOCIDO)
            else -> ResultadoDespacho.Fallo(ErrorCarga.DESCONOCIDO)
        }
    } catch (error: IOException) {
        ResultadoDespacho.Fallo(ErrorCarga.SIN_CONEXION)
    }

    /** Despachos de hoy en las mangueras indicadas, del más reciente al más antiguo. */
    suspend fun deHoy(mangueras: Set<Int>): Resultado<List<DespachoDto>> = try {
        Resultado.Exito(api.listarDeHoy().filter { it.mangueraId in mangueras })
    } catch (error: HttpException) {
        if (error.code() == 401) almacen.borrar()
        Resultado.Fallo(if (error.code() == 401) ErrorCarga.SESION_VENCIDA else ErrorCarga.DESCONOCIDO)
    } catch (error: IOException) {
        Resultado.Fallo(ErrorCarga.SIN_CONEXION)
    }

    /** El "detail" del error RFC 9457 que manda la API, si viene. */
    private fun detalleDe(error: HttpException): String? = runCatching {
        JsonParser.parseString(error.response()?.errorBody()?.string().orEmpty()).asJsonObject.get("detail")?.asString
    }.getOrNull()
}
