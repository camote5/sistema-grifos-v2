package com.tecsup.grifo.movil.datos.remoto

import com.tecsup.grifo.movil.datos.remoto.dto.PrecioHistorialDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioPorEstacionDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioRequest
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.PUT
import retrofit2.http.Path
import retrofit2.http.Query

/** Combustibles y sus precios. */
interface ProductosApi {

    @GET("api/v1/productos")
    suspend fun combustibles(
        @Query("tipo") tipo: String = "COMBUSTIBLE",
        @Query("soloActivos") soloActivos: Boolean = true,
    ): List<ProductoDto>

    /** El precio que cobra cada estación (solo lectura). */
    @GET("api/v1/productos/{id}/precios-por-estacion")
    suspend fun preciosPorEstacion(@Path("id") productoId: Int): List<PrecioPorEstacionDto>

    /** Historial, del más reciente al más antiguo. Sin estacionId, el de toda la empresa. */
    @GET("api/v1/productos/{id}/precios")
    suspend fun historial(@Path("id") productoId: Int, @Query("estacionId") estacionId: Int? = null): List<PrecioHistorialDto>

    /** Con ms-precios activo, la API responde 409: los precios los publica ese servicio. */
    @PUT("api/v1/productos/{id}/precio")
    suspend fun cambiarPrecio(@Path("id") productoId: Int, @Body solicitud: PrecioRequest): ProductoDto
}
