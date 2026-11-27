package com.tecsup.grifo.movil.di

import android.content.Context
import com.tecsup.grifo.movil.BuildConfig
import com.tecsup.grifo.movil.datos.AsistenteRepository
import com.tecsup.grifo.movil.datos.AuthRepository
import com.tecsup.grifo.movil.datos.ControlDeSesion
import com.tecsup.grifo.movil.datos.MonitoreoRepository
import com.tecsup.grifo.movil.datos.PanoramaRepository
import com.tecsup.grifo.movil.datos.PreciosRepository
import com.tecsup.grifo.movil.datos.ReportesRepository
import com.tecsup.grifo.movil.datos.local.DataStoreAlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.AsistenteApi
import com.tecsup.grifo.movil.datos.remoto.AuthApi
import com.tecsup.grifo.movil.datos.remoto.EstacionesApi
import com.tecsup.grifo.movil.datos.remoto.MonitoreoApi
import com.tecsup.grifo.movil.datos.remoto.PanoramaApi
import com.tecsup.grifo.movil.datos.remoto.ProductosApi
import com.tecsup.grifo.movil.datos.remoto.ReportesApi
import com.tecsup.grifo.movil.datos.remoto.TokenInterceptor
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory

/** Inyección de dependencias manual: un solo lugar donde se arman la API y los repositorios. */
class Contenedor(contexto: Context) {

    private val almacen = DataStoreAlmacenSesion(contexto)

    private val http = OkHttpClient.Builder()
        .addInterceptor(TokenInterceptor(almacen))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val retrofit = Retrofit.Builder()
        .baseUrl(BuildConfig.API_BASE_URL)
        .client(http)
        .addConverterFactory(GsonConverterFactory.create())
        .build()

    val controlDeSesion = ControlDeSesion()
    val authRepository = AuthRepository(retrofit.create(AuthApi::class.java), almacen, control = controlDeSesion)
    val monitoreoRepository = MonitoreoRepository(
        retrofit.create(MonitoreoApi::class.java), retrofit.create(EstacionesApi::class.java), almacen, controlDeSesion)
    val preciosRepository = PreciosRepository(retrofit.create(ProductosApi::class.java), almacen, controlDeSesion)
    val reportesRepository = ReportesRepository(retrofit.create(ReportesApi::class.java), almacen, controlDeSesion)
    val panoramaRepository = PanoramaRepository(retrofit.create(PanoramaApi::class.java), almacen, controlDeSesion)

    // El asistente consulta varios datos y redacta con la IA: puede tardar más que el resto.
    val asistenteRepository = AsistenteRepository(
        retrofit.newBuilder().client(http.newBuilder().readTimeout(90, TimeUnit.SECONDS).build()).build()
            .create(AsistenteApi::class.java),
        almacen,
        controlDeSesion,
    )
}
