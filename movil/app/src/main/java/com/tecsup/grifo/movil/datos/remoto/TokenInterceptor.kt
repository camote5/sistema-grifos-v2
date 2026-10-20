package com.tecsup.grifo.movil.datos.remoto

import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.Response

/** Agrega el token de la sesión a cada llamada a la API. OkHttp lo ejecuta fuera del hilo principal. */
class TokenInterceptor(private val almacen: AlmacenSesion) : Interceptor {

    override fun intercept(chain: Interceptor.Chain): Response {
        val token = runBlocking { almacen.leer()?.token }
        val solicitud = chain.request()
        if (token == null || solicitud.header("Authorization") != null) return chain.proceed(solicitud)
        return chain.proceed(solicitud.newBuilder().header("Authorization", "Bearer $token").build())
    }
}
