package com.tecsup.grifo.movil.prueba

import com.tecsup.grifo.movil.datos.Sesion
import com.tecsup.grifo.movil.datos.local.AlmacenSesion
import com.tecsup.grifo.movil.datos.remoto.AuthApi
import com.tecsup.grifo.movil.datos.remoto.LoginRequest
import com.tecsup.grifo.movil.datos.remoto.TokenDto
import com.tecsup.grifo.movil.datos.remoto.UsuarioDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import retrofit2.HttpException
import retrofit2.Response

/** Sesión guardada en memoria, en lugar de DataStore. */
class AlmacenEnMemoria(var sesion: Sesion? = null) : AlmacenSesion {
    override suspend fun leer() = sesion
    override suspend fun guardar(sesion: Sesion) { this.sesion = sesion }
    override suspend fun borrar() { sesion = null }
}

/** API de inicio de sesión simulada: responde lo que diga cada prueba y guarda lo que recibió. */
class AuthApiFalsa(var responder: (LoginRequest) -> TokenDto = { token("DUENO") }) : AuthApi {
    val recibidas = mutableListOf<LoginRequest>()
    override suspend fun iniciarSesion(solicitud: LoginRequest): TokenDto {
        recibidas += solicitud
        return responder(solicitud)
    }
}

fun token(rol: String, username: String = "maria.vargas") =
    TokenDto("token-de-$username", "Bearer", 28_800, UsuarioDto(7, username, rol, true, "María Vargas"))

/** Un error HTTP de la API con su cuerpo RFC 9457. */
fun errorHttp(codigo: Int, detalle: String? = null, confirmacion: String? = null) = HttpException(Response.error<Any>(codigo,
    (if (detalle != null) """{"status":$codigo,"detail":"$detalle"${if (confirmacion != null) ""","confirmacion":"$confirmacion"""" else ""}}""" else "{}").toResponseBody()))

/** Hace que viewModelScope corra en el hilo de la prueba. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReglaDispatcherPrincipal : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(UnconfinedTestDispatcher())
    override fun finished(description: Description) = Dispatchers.resetMain()
}
