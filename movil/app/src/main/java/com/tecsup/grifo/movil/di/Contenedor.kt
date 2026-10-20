package com.tecsup.grifo.movil.di

import android.content.Context
import com.tecsup.grifo.movil.BuildConfig
import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.local.DataStoreAlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.AuthApi
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

/** Inyección de dependencias manual: un solo lugar donde se arman la API y los repositorios. */
class Contenedor(contexto: Context) {

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(http)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    val authRepository = AuthRepository(retrofit.create(AuthApi::class.java), DataStoreAlmacenSesion(contexto))
}
