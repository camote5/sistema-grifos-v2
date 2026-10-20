package com.tecsup.grifo.movil.datos.remoto

import java.math.BigDecimal
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Query

/** Despachos de la API (GRIFO-38). Galones y montos con BigDecimal: nunca Double. */
interface DespachoApi {

    /** 201 si es nuevo; 200 con el despacho ya guardado si el uuid se repite. */
    @POST("api/v1/despachos")
    suspend fun registrar(@Body solicitud: DespachoRequest): DespachoDto

    /** Despachos de hoy, opcionalmente de una manguera. */
    @GET("api/v1/despachos")
    suspend fun listarDeHoy(@Query("mangueraId") mangueraId: Int? = null): List<DespachoDto>
}

/** La app no manda precio ni monto: los calcula la API con el precio vigente. */
data class DespachoRequest(val uuidDispositivo: String, val mangueraId: Int, val galones: BigDecimal)

data class DespachoDto(
    val id: Long,
    val uuidDispositivo: String,
    val mangueraId: Int,
    val mangueraNumero: Int,
    val surtidor: String,
    val producto: String,
    val fechaHora: String,
    val galones: BigDecimal,
    val precioUnitario: BigDecimal,
    val monto: BigDecimal,
)
