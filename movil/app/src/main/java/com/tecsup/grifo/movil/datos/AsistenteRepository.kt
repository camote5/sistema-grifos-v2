package com.tecsup.grifo.movil.datos

import com.google.gson.JsonParser
import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.AsistenteApi
import com.tecsup.grifo.movil.datos.remoto.PreguntaRequest
import com.tecsup.grifo.movil.datos.remoto.RespuestaAsistenteDto
import java.io.IOException
import retrofit2.HttpException

/** Preguntas al asistente de IA. Con 401 la sesión ya no vale: se borra y la app vuelve al inicio. */
class AsistenteRepository(private val api: AsistenteApi, private val almacen: AlmacenSesion) {

    suspend fun preguntar(texto: String): Resultado<RespuestaAsistenteDto> = try {
        Resultado.Exito(api.preguntar(PreguntaRequest(texto)))
    } catch (error: HttpException) {
        when (error.code()) {
            401 -> {
                almacen.borrar()
                Resultado.Fallo(ErrorCarga.SESION_VENCIDA)
            }
            403, 422, 429 -> Resultado.Fallo(ErrorCarga.REGLA, detalle(error))
            else -> Resultado.Fallo(ErrorCarga.DESCONOCIDO)
        }
    } catch (error: IOException) {
        Resultado.Fallo(ErrorCarga.SIN_CONEXION)
    }

    private fun detalle(error: HttpException): String? = runCatching {
        JsonParser.parseString(error.response()?.errorBody()?.string()).asJsonObject.get("detail").asString
    }.getOrNull()
}
