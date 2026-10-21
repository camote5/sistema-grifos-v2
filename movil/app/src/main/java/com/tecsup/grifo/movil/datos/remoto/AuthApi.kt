package com.tecsup.grifo.movil.datos.remoto

import retrofit2.http.Body
import retrofit2.http.POST

/** Inicio de sesión de la API (GRIFO-18). El dueño entra sin terminal. */
interface AuthApi {

    @POST("api/v1/auth/login")
    suspend fun iniciarSesion(@Body solicitud: LoginRequest): TokenDto
}

data class LoginRequest(val username: String, val password: String)

data class TokenDto(val token: String, val tipo: String, val expiraEnSegundos: Long, val usuario: UsuarioDto)

data class UsuarioDto(val id: Int, val username: String, val rol: String, val activo: Boolean, val nombre: String? = null)
