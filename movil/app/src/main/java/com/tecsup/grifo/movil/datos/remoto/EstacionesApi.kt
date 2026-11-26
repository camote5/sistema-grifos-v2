package com.tecsup.grifo.movil.datos.remoto

import com.tecsup.grifo.movil.datos.remoto.dto.BloqueoRequest
import com.tecsup.grifo.movil.datos.remoto.dto.EstacionDto
import retrofit2.http.Body
import retrofit2.http.POST
import retrofit2.http.Path

/** El bloqueo de emergencia de una estación. */
interface EstacionesApi {

    @POST("api/v1/estaciones/{id}/bloqueo")
    suspend fun bloqueo(@Path("id") estacionId: Int, @Body solicitud: BloqueoRequest): EstacionDto
}
