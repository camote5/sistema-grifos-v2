package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.AsistenteApi
import com.tecsup.grifo.movil.datos.remoto.PaginaDeHistorialDto
import com.tecsup.grifo.movil.datos.remoto.PreguntaRequest
import com.tecsup.grifo.movil.datos.remoto.RespuestaAsistenteDto
import com.tecsup.grifo.movil.datos.remoto.RevisionDeAvisosDto
import com.tecsup.grifo.movil.datos.remoto.TurnoAnterior

/** Preguntas al asistente de IA. Con 401 la sesión ya no vale: se borra y la app vuelve al inicio. */
class AsistenteRepository(
    private val api: AsistenteApi,
    private val almacen: AlmacenSesion,
    private val control: ControlDeSesion = ControlDeSesion(),
) {

    /** historial: los turnos anteriores de la conversación; solo se envían los últimos [TURNOS_DE_MEMORIA]. */
    suspend fun preguntar(texto: String, historial: List<TurnoAnterior> = emptyList()): Resultado<RespuestaAsistenteDto> =
        llamarApi(almacen, control, reglas = setOf(403, 422, 429)) {
            api.preguntar(PreguntaRequest(texto, historial.takeLast(TURNOS_DE_MEMORIA).ifEmpty { null }))
        }

    /** Lo ya conversado, para volver a mostrarlo al abrir el asistente. Sin reglas propias: cualquier fallo es «sin historial». */
    suspend fun historial(antes: Long? = null): Resultado<PaginaDeHistorialDto> = llamarApi(almacen, control) { api.historial(antes) }

    /** Los avisos que el asistente escribe por iniciativa propia. Cualquier fallo es «sin avisos»: es un complemento. */
    suspend fun revisarAvisos(): Resultado<RevisionDeAvisosDto> = llamarApi(almacen, control) { api.revisarAvisos() }

    /** Las novedades de las sedes, igual que los avisos: cualquier fallo es «sin novedades». */
    suspend fun revisarNovedades(): Resultado<RevisionDeAvisosDto> = llamarApi(almacen, control) { api.revisarNovedades() }

    suspend fun marcarAvisosLeidos(): Resultado<RevisionDeAvisosDto> = llamarApi(almacen, control) { api.marcarAvisosLeidos() }

    companion object {
        /** Cuántos turnos anteriores se reenvían; el asistente tampoco mira más. */
        const val TURNOS_DE_MEMORIA = 4
    }
}
