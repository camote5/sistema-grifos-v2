package com.tecsup.grifo.movil.datos.remoto

import retrofit2.http.GET
import retrofit2.http.Query

/** Estructura física del grifo (GRIFO-31): islas, surtidores y mangueras con su producto. */
interface IslaApi {

    @GET("api/v1/islas")
    suspend fun listarIslas(@Query("soloActivas") soloActivas: Boolean = true): List<IslaDto>
}

data class IslaDto(val id: Int, val codigo: String, val nombre: String, val activo: Boolean, val surtidores: List<SurtidorDto>)

data class SurtidorDto(val id: Int, val codigo: String, val activo: Boolean, val mangueras: List<MangueraDto>)

data class MangueraDto(
    val id: Int,
    val numero: Int,
    val activo: Boolean,
    val tanqueId: Int,
    val tanqueCodigo: String,
    val productoId: Int,
    val productoCodigo: String,
    val productoNombre: String,
)
