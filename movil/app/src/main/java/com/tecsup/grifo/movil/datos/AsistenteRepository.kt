package com.tecsup.grifo.movil.datos

import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.AsistenteApi
import com.tecsup.grifo.movil.datos.remoto.PreguntaRequest
import com.tecsup.grifo.movil.datos.remoto.RespuestaAsistenteDto

/** Preguntas al asistente de IA. Con 401 la sesión ya no vale: se borra y la app vuelve al inicio. */
class AsistenteRepository(
    private val api: AsistenteApi,
    private val almacen: AlmacenSesion,
    private val control: ControlDeSesion = ControlDeSesion(),
) {

    suspend fun preguntar(texto: String): Resultado<RespuestaAsistenteDto> =
        llamarApi(almacen, control, reglas = setOf(403, 422, 429)) { api.preguntar(PreguntaRequest(texto)) }
}
