package com.tecsup.grifo.movil.datos.remoto

import com.tecsup.grifo.movil.datos.remoto.dto.CalculoDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioHistorialDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioPorEstacionDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioDeEmergenciaDto
import com.tecsup.grifo.movil.datos.remoto.dto.PrecioDeEmergenciaRequest
import com.tecsup.grifo.movil.datos.remoto.dto.ProductoDto
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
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

    /**
     * El dueño fija a mano el precio de un combustible en una sede (ms-precios, por la entrada del centro). Si el
     * precio se aleja del actual responde 409 con «confirmacion»: CONFIRMAR (ver el salto) o REPETIR (escribirlo de nuevo).
     */
    @POST("precios/api/v1/precios/emergencia")
    suspend fun fijarPrecio(@Body peticion: PrecioDeEmergenciaRequest): PrecioDeEmergenciaDto

    /**
     * Los últimos cálculos de ms-precios de una sede (por código: E01), del más reciente al más antiguo (`ORDER BY id
     * DESC`); limite entre 1 y 1000. Lectura para DUENO y ADMIN, por la entrada del centro.
     */
    @GET("precios/api/v1/calculos")
    suspend fun calculos(@Query("sede") sede: String, @Query("limite") limite: Int): List<CalculoDto?>?
}
