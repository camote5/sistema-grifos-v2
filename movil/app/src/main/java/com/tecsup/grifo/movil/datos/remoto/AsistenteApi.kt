package com.tecsup.grifo.movil.datos.remoto

import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

/** Asistente de IA (servicio ia/, docs/v2/backend.md 4.12): responde con los números reales del sistema. */
interface AsistenteApi {

    @POST("api/v1/asistente/preguntar")
    suspend fun preguntar(@Body pregunta: PreguntaRequest): RespuestaAsistenteDto

    /** Lo ya conversado por quien tiene la sesión: lo guarda el asistente en su máquina (los últimos turnos). */
    @GET("api/v1/asistente/historial")
    suspend fun historial(@Query("antes") antes: Long? = null): PaginaDeHistorialDto

    /**
     * Pide al asistente que revise si hay algo que avisar (4.28). Lo hace con la sesión de quien mira y, como mucho,
     * cada pocas horas: llamarlo seguido no cuesta nada.
     */
    @POST("api/v1/asistente/avisos/revisar")
    suspend fun revisarAvisos(): RevisionDeAvisosDto

    /** Escribe en el chat las novedades de las sedes que aún no vio quien mira (4.28, «Novedades en el chat»). */
    @POST("api/v1/asistente/novedades/revisar")
    suspend fun revisarNovedades(): RevisionDeAvisosDto

    @POST("api/v1/asistente/avisos/leidos")
    suspend fun marcarAvisosLeidos(): RevisionDeAvisosDto
}

/** nuevos: los avisos que el asistente acaba de escribir (ya guardados en el historial). sinLeer: cuántos faltan leer. */
data class RevisionDeAvisosDto(val nuevos: List<TurnoGuardadoDto?>? = null, val sinLeer: Int? = null)

/** Una página del historial, del turno más viejo al más nuevo. Todo anulable: lo lee Gson. */
data class PaginaDeHistorialDto(val turnos: List<TurnoGuardadoDto?>?, val hayMas: Boolean? = null)

/** inicio: con este turno empezó una conversación; los anteriores no cuentan para una pregunta de seguimiento. */
data class TurnoGuardadoDto(
    val id: Long?,
    val cuando: String?,
    val pregunta: String?,
    val inicio: Boolean?,
    val respuesta: RespuestaAsistenteDto?,
) {
    /** La hora que se muestra: la de una novedad es cuándo pasó (generadoEn), no cuándo la escribió el asistente. */
    val hora: String? get() = respuesta?.takeIf { it.novedad != null }?.generadoEn ?: cuando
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
    /** El asistente lo escribió por iniciativa propia (4.28): el turno no tiene pregunta. */
    val aviso: Boolean? = null,
    /** El gesto de PetroIA: "tranquilo", "alerta" o "contento". Sin él (un aviso de antes del 29/11/26), tranquilo. */
    val gesto: String? = null,
    /** El tipo de novedad (4.29), cuando el mensaje es una novedad; su generadoEn es la hora en que pasó. */
    val novedad: String? = null,
    /** Lo hizo quien mira: no cuenta como no leído, no cambia el gesto ni asoma en el globito. */
    val propio: Boolean? = null,
    /** La sección donde se atiende lo avisado (4.28): un nombre («tanques», «comprobantes»), no una ruta. */
    val destino: String? = null,
    /** Preguntas a un toque que propone esta respuesta (4.32): con qué seguir o qué quiso decir la persona. */
    val sugerencias: List<SugerenciaDto?>? = null,
)

data class SugerenciaDto(val texto: String?, val pregunta: String?)

/** Un título, sus renglones (sueltos o en grupos con subtítulo) y una nota al pie. */
/** Todo anulable: Gson no respeta los tipos de Kotlin y un JSON raro puede traer null en cualquier sitio. */
data class BloqueDto(val titulo: String?, val grupos: List<GrupoDto?>?, val nota: String?)

data class GrupoDto(val titulo: String?, val renglones: List<String?>?)
