package com.tecsup.grifo.movil.datos.remoto

import retrofit2.http.Body
import retrofit2.http.POST

/** Asistente de IA (servicio ia/, docs/v2/backend.md 4.12): responde con los números reales del sistema. */
interface AsistenteApi {

    @POST("api/v1/asistente/preguntar")
    suspend fun preguntar(@Body pregunta: PreguntaRequest): RespuestaAsistenteDto
}

data class PreguntaRequest(val pregunta: String)

/** origen: "modelo" (redactó la IA y se verificó cada cifra) o "plantilla" (armada en código). */
data class RespuestaAsistenteDto(
    val respuesta: String,
    val herramienta: String?,
    val origen: String?,
    val generadoEn: String?,
)
