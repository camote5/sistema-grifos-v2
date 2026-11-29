package com.tecsup.grifo.movil.datos

import com.google.gson.JsonParser
import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import java.io.IOException
import retrofit2.HttpException

/** Por qué falló una consulta o un cambio. REGLA trae el mensaje de la API para mostrarlo. */
enum class ErrorCarga { SIN_CONEXION, SESION_VENCIDA, REGLA, DESCONOCIDO }

sealed interface Resultado<out T> {
    data class Exito<T>(val dato: T) : Resultado<T>

    /** mensaje es el campo detail del error de la API; codigo, el estado HTTP (null si no hubo respuesta). */
    data class Fallo(val error: ErrorCarga, val mensaje: String? = null, val codigo: Int? = null,
        /** Solo en un 409 de precios: qué comprobación falta (CONFIRMAR o REPETIR). */
        val confirmacion: String? = null) : Resultado<Nothing>
}

/**
 * Ejecuta una llamada a la API y la convierte en Resultado. Con 401 la sesión ya no vale: se borra del
 * dispositivo y se avisa a la navegación (ControlDeSesion). reglas son los códigos HTTP cuyo mensaje se le muestra al usuario tal cual.
 */
internal suspend fun <T> llamarApi(
    almacen: AlmacenSesion,
    control: ControlDeSesion,
    reglas: Set<Int> = REGLAS_DE_LA_API,
    accion: suspend () -> T,
): Resultado<T> = try {
    Resultado.Exito(accion())
} catch (error: HttpException) {
    when (val codigo = error.code()) {
        401 -> {
            almacen.borrar()
            control.alVencer()
            Resultado.Fallo(ErrorCarga.SESION_VENCIDA, codigo = codigo)
        }
        in reglas -> cuerpo(error).let { Resultado.Fallo(ErrorCarga.REGLA, it?.get("detail")?.takeIf { d -> !d.isJsonNull }?.asString, codigo,
            it?.get("confirmacion")?.takeIf { c -> !c.isJsonNull }?.asString) }
        else -> Resultado.Fallo(ErrorCarga.DESCONOCIDO, codigo = codigo)
    }
} catch (error: IOException) {
    Resultado.Fallo(ErrorCarga.SIN_CONEXION)
}

internal val REGLAS_DE_LA_API = setOf(403, 409, 422)

/** El cuerpo del error RFC 9457 de la API (detail y, en precios, confirmacion); null si no es JSON. */
private fun cuerpo(error: HttpException): com.google.gson.JsonObject? = try {
    error.response()?.errorBody()?.string()?.let { JsonParser.parseString(it).asJsonObject }
} catch (e: Exception) {
    null
}
