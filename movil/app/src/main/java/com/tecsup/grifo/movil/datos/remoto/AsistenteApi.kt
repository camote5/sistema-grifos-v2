package com.tecsup.grifo.movil.datos.remoto

import retrofit2.http.Body
import retrofit2.http.POST

/** Asistente de IA (servicio ia/, docs/v2/backend.md 4.12): responde con los números reales del sistema. */
interface AsistenteApi {

    @POST("api/v1/asistente/preguntar")
    suspend fun preguntar(@Body pregunta: PreguntaRequest): RespuestaAsistenteDto
}

/**
 * historial: los turnos anteriores de esta conversación. El asistente los usa solo para entender una pregunta de
 * seguimiento («¿y ayer?»), nunca para redactar. Sin turnos va en null y no viaja.
 */
data class PreguntaRequest(val pregunta: String, val historial: List<TurnoAnterior>? = null)

/** Un turno anterior: la pregunta y lo que el asistente eligió para responderla (su «contexto»), sin cifras. */
data class TurnoAnterior(
    val pregunta: String,
    val herramienta: String?,
    val periodo: String?,
    val fecha: String?,
    val trabajador: String?,
    val elemento: String?,
    val comprobante: String?,
    val sede: String?,
)

/** Lo que el asistente eligió en un turno: la consulta y sus parámetros. No lleva cifras ni el texto de la respuesta. */
data class ContextoDto(
    val herramienta: String?,
    val periodo: String?,
    val fecha: String?,
    val trabajador: String?,
    val elemento: String?,
    val comprobante: String?,
    val sede: String?,
)

/** origen: "modelo" (redactó la IA y se verificó cada cifra) o "plantilla" (armada en código). */
data class RespuestaAsistenteDto(
    val respuesta: String,
    val herramienta: String?,
    val origen: String?,
    val generadoEn: String?,
    val contexto: ContextoDto? = null,
    /** La misma respuesta con estructura, armada en código con los datos. Un asistente sin actualizar no la envía. */
    val bloques: List<BloqueDto?>? = null,
    /** La frase que redactó la IA, si redactó: va sobre los bloques. */
    val resumen: String? = null,
)

/** Un título, sus renglones (sueltos o en grupos con subtítulo) y una nota al pie. */
/** Todo anulable: Gson no respeta los tipos de Kotlin y un JSON raro puede traer null en cualquier sitio. */
data class BloqueDto(val titulo: String?, val grupos: List<GrupoDto?>?, val nota: String?)

data class GrupoDto(val titulo: String?, val renglones: List<String?>?)
