package com.tecsup.grifo.movil.datos.remoto

import com.tecsup.grifo.movil.datos.remoto.dto.EstacionEnVivoDto
import com.tecsup.grifo.movil.datos.remoto.dto.ResumenEjecutivoDto
import retrofit2.http.GET
import retrofit2.http.Path

/** Lo que la app del dueño ve en vivo (docs/v2/backend.md 4.8). Los montos llegan como BigDecimal. */
interface MonitoreoApi {

    @GET("api/v1/monitoreo/resumen")
    suspend fun resumen(): ResumenEjecutivoDto

    @GET("api/v1/monitoreo/estaciones/{id}")
    suspend fun estacion(@Path("id") id: Int): EstacionEnVivoDto
}
