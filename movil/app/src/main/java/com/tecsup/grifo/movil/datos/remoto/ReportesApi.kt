package com.tecsup.grifo.movil.datos.remoto

import com.tecsup.grifo.movil.datos.remoto.dto.PuntoDeSerieDto
import com.tecsup.grifo.movil.datos.remoto.dto.ReporteDto
import com.tecsup.grifo.movil.datos.remoto.dto.TotalDeDiaDto
import retrofit2.http.GET
import retrofit2.http.Query

/** Reportes por período y la serie de ventas por día (docs/v2/backend.md 4.7). Sin estacionId, toda la empresa. */
interface ReportesApi {

    /** fecha: 2026-11-26. */
    @GET("api/v1/reportes/diario")
    suspend fun diario(@Query("fecha") fecha: String, @Query("estacionId") estacionId: Int?): ReporteDto

    /** semana: 2026-W48 (semana ISO, de lunes a domingo). */
    @GET("api/v1/reportes/semanal")
    suspend fun semanal(@Query("semana") semana: String, @Query("estacionId") estacionId: Int?): ReporteDto

    /** mes: 2026-11. */
    @GET("api/v1/reportes/mensual")
    suspend fun mensual(@Query("mes") mes: String, @Query("estacionId") estacionId: Int?): ReporteDto

    /** Una fila por día con ventas, sumando las estaciones (o la elegida): la API da el total, la app no suma. */
    @GET("api/v1/reportes/serie/dias")
    suspend fun serieDeDias(
        @Query("desde") desde: String,
        @Query("hasta") hasta: String,
        @Query("estacionId") estacionId: Int?,
    ): List<TotalDeDiaDto>

    /** Una fila por día y estación con ventas; hasta 92 días. */
    @GET("api/v1/reportes/serie")
    suspend fun serie(
        @Query("desde") desde: String,
        @Query("hasta") hasta: String,
        @Query("estacionId") estacionId: Int?,
    ): List<PuntoDeSerieDto>
}
