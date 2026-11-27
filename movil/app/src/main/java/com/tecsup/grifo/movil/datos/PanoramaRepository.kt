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
            is Resultado.Exito -> Resultado.Exito(r.dato.normalizado())
            is Resultado.Fallo -> r
        }
    } catch (error: JsonParseException) {
        Resultado.Fallo(ErrorCarga.DESCONOCIDO)
    }
}

/** Gson deja en null los campos que faltan, aunque el tipo no lo permita: las listas ausentes quedan vacías. */
private fun PanoramaDto.normalizado(): PanoramaDto = copy(
    senales = senales.omitirNulo(),
    alertas = alertas.omitirNulo(),
    pronostico = pronostico?.let { it.copy(condiciones = it.condiciones.omitirNulo()) },
)

@Suppress("USELESS_CAST", "KotlinConstantConditions")
private fun <T> List<T>.omitirNulo(): List<T> = (this as List<T>?) ?: emptyList()
