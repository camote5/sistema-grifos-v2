package com.tecsup.grifo.movil.datos

import com.google.gson.JsonParseException
import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.PanoramaApi
import com.tecsup.grifo.movil.datos.remoto.dto.PanoramaDto

/**
 * Panorama de precios del dueño. Cualquier cosa que no sea un panorama legible (ruta inexistente, 501, cuerpo ilegible,
 * sin red) es un Fallo: la pantalla lo trata como «no disponible», sin error. Con 401 la sesión se borra y se avisa.
 */
class PanoramaRepository(
    private val api: PanoramaApi,
    private val almacen: AlmacenSesion,
    private val control: ControlDeSesion = ControlDeSesion(),
) {

    suspend fun panorama(): Resultado<PanoramaDto> = try {
        when (val r = llamarApi(almacen, control) { api.panorama() }) {
            is Resultado.Exito -> r.dato?.let { Resultado.Exito(it.normalizado()) } ?: Resultado.Fallo(ErrorCarga.DESCONOCIDO)
            is Resultado.Fallo -> r
        }
    } catch (error: JsonParseException) {
        Resultado.Fallo(ErrorCarga.DESCONOCIDO)
    } catch (error: NullPointerException) {
        // Con un 204 o un cuerpo «null», Retrofit lanza KotlinNullPointerException aunque el tipo admita nulo.
        Resultado.Fallo(ErrorCarga.DESCONOCIDO)
    }
}

/** Gson deja en null los campos que faltan y los elementos nulos de las listas, aunque el tipo no lo permita. */
private fun PanoramaDto.normalizado(): PanoramaDto = copy(
    senales = senales.sinNulos(),
    alertas = alertas.sinNulos(),
    pronostico = pronostico?.let { it.copy(condiciones = it.condiciones.sinNulos()) },
)

@Suppress("USELESS_CAST", "KotlinConstantConditions")
private fun <T> List<T>.sinNulos(): List<T> = (this as List<T?>?)?.filterNotNull().orEmpty()
