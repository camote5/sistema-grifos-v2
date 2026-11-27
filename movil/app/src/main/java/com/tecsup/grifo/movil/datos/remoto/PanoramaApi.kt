package com.tecsup.grifo.movil.datos.remoto

import com.tecsup.grifo.movil.datos.remoto.dto.PanoramaDto
import retrofit2.http.GET

/** Panorama de precios: señales, pronóstico de la próxima lista y alertas (docs/v2/backend.md 4.17). Solo lectura, rol DUENO. */
interface PanoramaApi {

    @GET("api/v1/precios/panorama")
    /** Nulo si el cuerpo viene vacío (204 o `null`): Retrofit lo permite solo con un tipo que admite nulo. */
    suspend fun panorama(): PanoramaDto?
}
